package com.flightplatform.backend.security;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.flightplatform.backend.dto.BookingDtos;
import com.flightplatform.backend.dto.PassengerDtos;
import com.flightplatform.backend.entity.*;
import com.flightplatform.backend.repository.*;
import com.flightplatform.backend.service.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;

import static org.hamcrest.Matchers.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;

/**
 * Check-in phase 1 (docs/features/checkin-design.md §0): system add-on code, airport country code, masked document
 * number, standard seat price per aircraft and a manifest built from passengers. Real security filter, H2.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class CheckinPhase1ApiIntegrationTest {
    private static final String PASSWORD = "ValidPassword123!";
    private static final AtomicInteger CODES = new AtomicInteger(21_000);

    @Autowired MockMvc mvc;
    @Autowired UserService userService;
    @Autowired AirlineRepository airlineRepository;
    @Autowired AircraftRepository aircraftRepository;
    @Autowired AircraftSeatRepository aircraftSeatRepository;
    @Autowired AirportRepository airportRepository;
    @Autowired FlightFareService fareService;
    @Autowired com.flightplatform.backend.service.FlightService flightService;
    @Autowired AddonRepository addonRepository;
    @Autowired BookingService bookingService;
    @Autowired PassengerRepository passengerRepository;
    @Autowired FlightAddonPriceRepository addonPriceRepository;
    private final ObjectMapper json = new ObjectMapper();

    // ---------- (c) PRIORITY_BOARDING is a system add-on: it keeps its code and cannot be deleted

    @Test
    void thePriorityBoardingAddonCannotBeDeletedAndKeepsItsCode() throws Exception {
        Addon priority = priorityAddon();
        String admin = login(user(UserRole.PLATFORM_ADMIN, null));

        mvc.perform(delete("/api/v1/addons/{id}", priority.getId()).header("Authorization", admin))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.message", containsString("system add-on")));
        mvc.perform(put("/api/v1/addons/{id}", priority.getId()).header("Authorization", admin).contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("name", "Priority boarding plus", "description", "renamed",
                                "price", 16.00, "currency", "EUR", "addonType", "SERVICE"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Priority boarding plus"))
                .andExpect(jsonPath("$.code").value(AddonCodes.PRIORITY_BOARDING))
                .andExpect(jsonPath("$.system").value(true));
        assertEquals(AddonCodes.PRIORITY_BOARDING, addonRepository.findById(priority.getId()).orElseThrow().getCode());
    }

    @Test
    void anOrdinaryAddonHasNoCodeAndIsNotASystemAddon() throws Exception {
        String admin = login(user(UserRole.PLATFORM_ADMIN, null));
        mvc.perform(post("/api/v1/addons").header("Authorization", admin).contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("name", "Phase 1 extra " + UUID.randomUUID(), "price", 5.00,
                                "currency", "EUR", "addonType", "SERVICE", "code", AddonCodes.PRIORITY_BOARDING))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.code").value(nullValue()))
                .andExpect(jsonPath("$.system").value(false));
    }

    @Test
    void theFlightAddonOfferCarriesTheSystemCodeSoTheBookingFlowCanFindPriorityBoarding() throws Exception {
        Trip trip = trip(null);
        Addon priority = priorityAddon();
        FlightAddonPrice offer = new FlightAddonPrice(); offer.setFlight(trip.flight); offer.setAddon(priority);
        offer.setPrice(new BigDecimal("12.00")); offer.setCurrency("EUR");
        addonPriceRepository.save(offer);

        mvc.perform(get("/api/v1/flights/{id}/addons", trip.flight.getId()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].addonId").value(priority.getId()))
                .andExpect(jsonPath("$[0].code").value(AddonCodes.PRIORITY_BOARDING))
                .andExpect(jsonPath("$[0].price").value(12.00));
    }

    // ---------- (b) the airport country code is required and must be an ISO-3166 alpha-2 code

    @Test
    void anAirportNeedsAValidIsoCountryCode() throws Exception {
        String admin = login(user(UserRole.PLATFORM_ADMIN, null));
        String code = freeIata();
        Map<String, Object> airport = new HashMap<>(Map.of("name", "Phase airport", "iataCode", code, "city", "Cluj",
                "country", "Romania", "timezone", "Europe/Bucharest"));

        mvc.perform(post("/api/v1/airports").header("Authorization", admin).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(airport))).andExpect(status().isBadRequest());
        airport.put("countryCode", "XX");
        mvc.perform(post("/api/v1/airports").header("Authorization", admin).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(airport))).andExpect(status().isUnprocessableEntity());
        airport.put("countryCode", "ro");
        String body = mvc.perform(post("/api/v1/airports").header("Authorization", admin).contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(airport)))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.countryCode").value("RO"))
                .andReturn().getResponse().getContentAsString();
        long id = json.readTree(body).get("id").asLong();

        airport.put("countryCode", "RUS");
        mvc.perform(put("/api/v1/airports/{id}", id).header("Authorization", admin).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(airport))).andExpect(status().isBadRequest());
        airport.put("countryCode", "MD");
        mvc.perform(put("/api/v1/airports/{id}", id).header("Authorization", admin).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(airport))).andExpect(status().isOk()).andExpect(jsonPath("$.countryCode").value("MD"));
        mvc.perform(get("/api/v1/airports/{code}", code)).andExpect(status().isOk()).andExpect(jsonPath("$.countryCode").value("MD"));
    }

    // ---------- (a) the document number is masked in every passenger response

    @Test
    void thePassportNumberIsMaskedInPassengerResponsesAndAMaskedValueSentBackKeepsTheOriginal() throws Exception {
        Trip trip = trip(null);
        User customer = user(UserRole.CUSTOMER, null);
        Booking booking = bookingService.createBooking(customer.getId(), new BookingDtos.CreateRequest(
                List.of(new PassengerDtos.Request("Ana", "Pop", LocalDate.now().minusYears(30), "AB1234567", "RO", "+40712345678")),
                List.of(new BookingDtos.ItinerarySelection(trip.flight.getId(), trip.fare.getId(), List.of(), List.of()))));
        String token = login(customer);

        mvc.perform(get("/api/v1/bookings/{id}/passengers", booking.getId()).header("Authorization", token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].passportNumber").value("•••• 4567"))
                .andExpect(content().string(not(containsString("AB1234567"))));
        mvc.perform(get("/api/v1/bookings/{id}", booking.getId()).header("Authorization", token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.passengers[0].passportNumber").value("•••• 4567"))
                .andExpect(content().string(not(containsString("AB1234567"))));

        Long passengerId = passengerRepository.findByBooking_Id(booking.getId()).getFirst().getId();
        mvc.perform(put("/api/v1/bookings/{b}/passengers/{p}", booking.getId(), passengerId).header("Authorization", token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("firstName", "Ana", "lastName", "Pop", "dateOfBirth", LocalDate.now().minusYears(30).toString(),
                                "passportNumber", "•••• 4567", "nationality", "RO", "phoneNumber", "+40712345678"))))
                .andExpect(status().isOk());
        assertEquals("AB1234567", passengerRepository.findById(passengerId).orElseThrow().getPassportNumber());
    }

    // ---------- standard seat price per aircraft (D-CI-2), managed by the airline admin

    @Test
    void theAirlineAdminSetsTheStandardSeatPriceOfAnAircraft() throws Exception {
        Airline airline = airline();
        String token = login(user(UserRole.AIRLINE_ADMIN, airline));
        Map<String, Object> request = new HashMap<>(Map.of("model", "Phase A320", "registrationNumber", "PH" + CODES.incrementAndGet(), "totalSeats", 120));

        String body = mvc.perform(post("/api/v1/airline-admin/aircraft").header("Authorization", token).contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(request)))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.aircraft.standardSeatPrice").value(8.00))
                .andReturn().getResponse().getContentAsString();
        long id = json.readTree(body).get("aircraft").get("id").asLong();

        request.put("standardSeatPrice", -1);
        mvc.perform(put("/api/v1/airline-admin/aircraft/{id}", id).header("Authorization", token).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(request))).andExpect(status().isBadRequest());
        request.put("standardSeatPrice", 10.50);
        mvc.perform(put("/api/v1/airline-admin/aircraft/{id}", id).header("Authorization", token).contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(request)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.aircraft.standardSeatPrice").value(10.50));
        assertEquals(0, new BigDecimal("10.50").compareTo(aircraftRepository.findById(id).orElseThrow().getStandardSeatPrice()));
    }

    // ---------- (d) the manifest starts from passengers, so passengers without a seat are listed

    @Test
    void theManifestListsPassengersWithoutASeatAndTheExportHasNoDocumentNumber() throws Exception {
        Airline airline = airline();
        Trip trip = trip(airline);
        User customer = user(UserRole.CUSTOMER, null);
        Long seatId = aircraftSeatRepository.findByAircraft_Id(trip.flight.getAircraft().getId()).getFirst().getId();
        bookingService.createBooking(customer.getId(), new BookingDtos.CreateRequest(
                List.of(new PassengerDtos.Request("Seated", "Traveller", LocalDate.now().minusYears(30), "ZX9988776", "RO", "+40712345678"),
                        new PassengerDtos.Request("Seatless", "Traveller", LocalDate.now().minusYears(31), "QW5544332", "RO", "+40712345679")),
                List.of(new BookingDtos.ItinerarySelection(trip.flight.getId(), trip.fare.getId(),
                        List.of(new BookingDtos.SegmentSelection(trip.flight.getSegments().getFirst().getId(),
                                List.of(new BookingDtos.SeatSelection(0, seatId)))), List.of()))));
        String token = login(user(UserRole.AIRLINE_ADMIN, airline));

        mvc.perform(get("/api/v1/airline-admin/manifest").param("flightId", String.valueOf(trip.flight.getId())).header("Authorization", token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.passengers.totalElements").value(2))
                .andExpect(jsonPath("$.passengers.content[?(@.passengerName == 'Seatless Traveller')].seatNumber").value(contains(nullValue())))
                .andExpect(jsonPath("$.passengers.content[?(@.passengerName == 'Seated Traveller')].seatNumber").value(contains("M1")));
        mvc.perform(get("/api/v1/airline-admin/manifest").param("flightId", String.valueOf(trip.flight.getId()))
                        .param("sortBy", "seat").header("Authorization", token))
                .andExpect(status().isOk()).andExpect(jsonPath("$.passengers.totalElements").value(2));
        mvc.perform(get("/api/v1/airline-admin/manifest").param("search", "seatless").header("Authorization", token))
                .andExpect(status().isOk()).andExpect(jsonPath("$.passengers.totalElements").value(1));
        mvc.perform(get("/api/v1/airline-admin/manifest/export").param("flightId", String.valueOf(trip.flight.getId())).header("Authorization", token))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Seatless Traveller")))
                .andExpect(content().string(not(containsString("QW5544332"))))
                .andExpect(content().string(not(containsString("ZX9988776"))));
    }

    // ---------- fixtures

    private record Trip(Flight flight, FlightFare fare) { }

    private Trip trip(Airline owner) {
        Airline airline = owner == null ? airline() : owner;
        Aircraft aircraft = new Aircraft(); aircraft.setAirline(airline); aircraft.setModel("Phase aircraft");
        aircraft.setRegistrationNumber("M" + UUID.randomUUID().toString().replace("-", "").substring(0, 9).toUpperCase()); aircraft.setTotalSeats(4);
        aircraft = aircraftRepository.save(aircraft);
        for (int i = 1; i <= 4; i++) {
            AircraftSeat seat = new AircraftSeat(); seat.setAircraft(aircraft); seat.setSeatNumber("M" + i); seat.setCabinClass(CabinClass.ECONOMY);
            aircraftSeatRepository.save(seat);
        }
        LocalDateTime departure = LocalDateTime.now(ZoneOffset.UTC).plusDays(12).withHour(9).withMinute(0).withSecond(0).withNano(0);
        FlightSegment segment = new FlightSegment(); segment.setSequenceNumber(1); segment.setAirline(airline); segment.setAircraft(aircraft);
        segment.setOriginAirport(airport()); segment.setDestinationAirport(airport()); segment.setFlightNumber("MF" + CODES.incrementAndGet());
        segment.setDepartureTime(departure); segment.setArrivalTime(departure.plusHours(2));
        Flight flight = new Flight(); flight.setSegments(new ArrayList<>(List.of(segment))); flight.setStatus(FlightStatus.SCHEDULED);
        flight = flightService.create(flight);
        FlightFare fare = new FlightFare(); fare.setFareName("Basic"); fare.setPrice(new BigDecimal("100.00")); fare.setCurrency("EUR");
        fare.setPersonalItemIncluded(true); fare.setCabinBagIncluded(false); fare.setCheckedBagsIncluded(0); fare.setChangesAllowed(false); fare.setRefundAllowed(false);
        return new Trip(flight, fareService.create(flight.getId(), fare));
    }

    private Addon priorityAddon() {
        return addonRepository.findAll().stream().filter(a -> AddonCodes.PRIORITY_BOARDING.equals(a.getCode())).findFirst().orElseGet(() -> {
            Addon addon = new Addon(); addon.setName("Priority boarding " + UUID.randomUUID()); addon.setDescription("system");
            addon.setAddonType(AddonType.SERVICE); addon.setPrice(new BigDecimal("15.00")); addon.setCurrency("EUR");
            addon.setCode(AddonCodes.PRIORITY_BOARDING);
            return addonRepository.save(addon);
        });
    }

    private Airline airline() {
        String sfx = UUID.randomUUID().toString().replace("-", "").substring(0, 7).toUpperCase();
        Airline airline = new Airline(); airline.setName("Phase " + sfx); airline.setCode("H" + sfx); airline.setCountry("Romania");
        return airlineRepository.save(airline);
    }

    private String freeIata() {
        StringBuilder code;
        do {
            int value = CODES.getAndIncrement();
            code = new StringBuilder(3);
            for (int i = 0; i < 3; i++) { code.append((char) ('A' + value % 26)); value /= 26; }
        } while (airportRepository.existsByIataCodeIgnoreCase(code.toString()));
        return code.toString();
    }

    private Airport airport() {
        String code = freeIata();
        Airport a = new Airport(); a.setName("Phase " + code); a.setIataCode(code); a.setCity("City " + code); a.setCountry("Romania");
        a.setCountryCode("RO"); a.setTimezone("UTC");
        return airportRepository.save(a);
    }

    private User user(UserRole role, Airline airline) {
        User u = new User(); u.setFirstName("Phase"); u.setLastName("User"); u.setEmail("ph1-" + UUID.randomUUID() + "@example.com");
        u.setPassword(PASSWORD); u.setRole(role); u.setAirline(airline); return userService.create(u);
    }

    private String login(User user) throws Exception {
        String body = mvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("email", user.getEmail(), "password", PASSWORD))))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        JsonNode node = json.readTree(body);
        return "Bearer " + node.get("accessToken").asText();
    }
}
