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
import java.time.LocalTime;
import java.time.ZoneOffset;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;

import static org.hamcrest.Matchers.containsString;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Audit 02 (platform admin), group 2: P-06, P-07 (DD-2), P-08 (DD-1), P-09 (DD-3), P-10, P-11. Real security filter, H2. */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class PlatformAdminCatalogIntegrationTest {
    private static final String PASSWORD = "ValidPassword123!";
    private static final AtomicInteger CODES = new AtomicInteger(19_000);

    @Autowired MockMvc mvc;
    @Autowired UserService userService;
    @Autowired AirlineRepository airlineRepository;
    @Autowired AircraftRepository aircraftRepository;
    @Autowired AircraftSeatRepository aircraftSeatRepository;
    @Autowired AirportRepository airportRepository;
    @Autowired FlightRepository flightRepository;
    @Autowired FlightFareService fareService;
    @Autowired FlightFareRepository fareRepository;
    @Autowired com.flightplatform.backend.service.FlightService flightService;
    @Autowired FlightScheduleRepository scheduleRepository;
    @Autowired AddonRepository addonRepository;
    @Autowired FlightAddonPriceRepository addonPriceRepository;
    @Autowired ServiceRepository serviceRepository;
    @Autowired FlightServiceRepository flightServiceRepository;
    @Autowired BookingService bookingService;
    private final ObjectMapper json = new ObjectMapper();

    // ---------- P-06: invalid paging is a client error, not a 500
    @Test
    void invalidPagingIsRejectedAsAClientError() throws Exception {
        String admin = admin();
        for (String q : List.of("size=1000", "size=0", "page=-1")) {
            mvc.perform(get("/api/v1/platform-admin/flights?" + q).header("Authorization", admin)).andExpect(status().isUnprocessableEntity());
            mvc.perform(get("/api/v1/platform-admin/bookings?" + q).header("Authorization", admin)).andExpect(status().isUnprocessableEntity());
        }
    }

    // ---------- P-07 (DD-2 = A): delete an add-on without bookings together with its per-flight prices
    @Test
    void unbookedAddonIsDeletedWithItsPerFlightPrices() throws Exception {
        Flight flight = flight("EUR");
        Addon addon = addon("Unbooked extra");
        offer(flight, addon);
        mvc.perform(delete("/api/v1/addons/{id}", addon.getId()).header("Authorization", admin())).andExpect(status().isNoContent());
        assertTrue(addonRepository.findById(addon.getId()).isEmpty());
        assertTrue(addonPriceRepository.findByFlight_IdAndAddon_Id(flight.getId(), addon.getId()).isEmpty());
    }

    @Test
    void bookedAddonIsNotDeletedAndTheReasonIsClear() throws Exception {
        Flight flight = flight("EUR");
        Addon addon = addon("Booked extra");
        offer(flight, addon);
        book(flight, List.of(new BookingDtos.AddonSelection(addon.getId(), 0, 1)));
        mvc.perform(delete("/api/v1/addons/{id}", addon.getId()).header("Authorization", admin()))
                .andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.message").value(containsString("booking")));
        assertTrue(addonRepository.findById(addon.getId()).isPresent());
    }

    // ---------- P-08 (DD-1 = A): delete a global service by detaching it from every flight
    @Test
    void globalServiceIsDetachedFromFlightsAndDeleted() throws Exception {
        Flight flight = flight("EUR");
        com.flightplatform.backend.entity.Service service = new com.flightplatform.backend.entity.Service();
        service.setName("Detachable " + UUID.randomUUID()); service = serviceRepository.save(service);
        com.flightplatform.backend.entity.FlightService link = new com.flightplatform.backend.entity.FlightService();
        link.setId(new FlightServiceId(flight.getId(), service.getId())); link.setFlight(flight); link.setService(service);
        flightServiceRepository.saveAndFlush(link);

        mvc.perform(delete("/api/v1/services/{id}", service.getId()).header("Authorization", admin())).andExpect(status().isNoContent());
        assertTrue(serviceRepository.findById(service.getId()).isEmpty());
        assertFalse(flightServiceRepository.existsByFlight_IdAndService_Id(flight.getId(), service.getId()));
    }

    // ---------- P-09 (DD-3 = A + generated flights refused)
    @Test
    void manualFlightWithoutBookingsIsDeletedWithFaresServicesAndPrices() throws Exception {
        Flight flight = flight("EUR");
        offer(flight, addon("Price of a deletable flight"));
        mvc.perform(delete("/api/v1/platform-admin/flights/{id}", flight.getId()).header("Authorization", admin())).andExpect(status().isNoContent());
        assertTrue(flightRepository.findById(flight.getId()).isEmpty());
        assertTrue(fareRepository.findByFlight_Id(flight.getId()).isEmpty());
    }

    @Test
    void bookedFlightIsNotDeletedAndCancelIsSuggested() throws Exception {
        Flight flight = flight("EUR");
        book(flight, List.of());
        mvc.perform(delete("/api/v1/platform-admin/flights/{id}", flight.getId()).header("Authorization", admin()))
                .andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.message").value(containsString("ancel")));
    }

    @Test
    void scheduleGeneratedFlightIsNotDeleted() throws Exception {
        Flight flight = flight("EUR");
        flight.setSchedule(schedule(flight)); flight.setScheduleDate(LocalDate.now().plusDays(3)); flightRepository.saveAndFlush(flight);
        mvc.perform(delete("/api/v1/platform-admin/flights/{id}", flight.getId()).header("Authorization", admin()))
                .andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.message").value(containsString("schedule")));
        assertTrue(flightRepository.findById(flight.getId()).isPresent());
        // The UI hides Delete for these flights: the API says which flights come from a schedule.
        mvc.perform(get("/api/v1/platform-admin/flights/{id}", flight.getId()).header("Authorization", admin()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.scheduleGenerated").value(true));
    }

    // ---------- P-10: the catalog form sets the add-on type and the baggage weight
    @Test
    void baggageAddonIsCreatedWithTypeAndWeight() throws Exception {
        String admin = admin();
        mvc.perform(post("/api/v1/addons").header("Authorization", admin).contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("name", "Bag 32 kg " + UUID.randomUUID(), "price", 60, "currency", "EUR", "addonType", "BAGGAGE", "baggageWeightKg", 32))))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.type").value("BAGGAGE")).andExpect(jsonPath("$.baggageWeightKg").value(32));
        mvc.perform(post("/api/v1/addons").header("Authorization", admin).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("name", "Bag without weight " + UUID.randomUUID(), "price", 60, "addonType", "BAGGAGE")))).andExpect(status().isUnprocessableEntity());
        mvc.perform(post("/api/v1/addons").header("Authorization", admin).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("name", "Meal with weight " + UUID.randomUUID(), "price", 9, "addonType", "SERVICE", "baggageWeightKg", 5)))).andExpect(status().isUnprocessableEntity());
    }

    // ---------- P-11: catalog prices are EUR and are offered only on EUR fares
    @Test
    void catalogAddonsAreEurAndOnlyOfferedOnEurFlights() throws Exception {
        String admin = admin();
        Flight eur = flight("EUR"), ron = flight("RON");
        mvc.perform(post("/api/v1/addons").header("Authorization", admin).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("name", "USD extra " + UUID.randomUUID(), "price", 5, "currency", "USD")))).andExpect(status().isUnprocessableEntity());
        String body = mvc.perform(post("/api/v1/addons").header("Authorization", admin).contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("name", "EUR extra " + UUID.randomUUID(), "price", 5, "currency", "EUR"))))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        long addonId = json.readTree(body).get("id").asLong();
        assertTrue(addonPriceRepository.findByFlight_IdAndAddon_Id(eur.getId(), addonId).isPresent());
        assertTrue(addonPriceRepository.findByFlight_IdAndAddon_Id(ron.getId(), addonId).isEmpty(), "no EUR price relabelled as RON");
        // DA-2 (audit 03): a new RON fare is refused outright.
        Flight newFlight = flight("EUR");
        FlightFare ronFare = fareRepository.findByFlight_Id(newFlight.getId()).getFirst();
        ronFare.setCurrency("RON");
        assertThrows(com.flightplatform.backend.exception.BusinessRuleException.class, () -> fareService.update(ronFare.getId(), ronFare));
    }

    // ---------- fixtures
    private String admin() throws Exception {
        User u = new User(); u.setFirstName("Catalog"); u.setLastName("Admin"); u.setEmail("cat-" + UUID.randomUUID() + "@example.com");
        u.setPassword(PASSWORD); u.setRole(UserRole.PLATFORM_ADMIN); u = userService.create(u);
        String body = mvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("email", u.getEmail(), "password", PASSWORD)))).andReturn().getResponse().getContentAsString();
        JsonNode node = json.readTree(body);
        return "Bearer " + node.get("accessToken").asText();
    }

    private Addon addon(String name) {
        Addon a = new Addon(); a.setName(name + " " + UUID.randomUUID()); a.setPrice(new BigDecimal("10.00")); a.setCurrency("EUR"); a.setAddonType(AddonType.SERVICE);
        return addonRepository.save(a);
    }

    private void offer(Flight flight, Addon addon) {
        FlightAddonPrice o = new FlightAddonPrice(); o.setFlight(flight); o.setAddon(addon); o.setPrice(new BigDecimal("10.00")); o.setCurrency("EUR");
        addonPriceRepository.saveAndFlush(o);
    }

    private void book(Flight flight, List<BookingDtos.AddonSelection> addons) {
        User c = new User(); c.setFirstName("Cat"); c.setLastName("Customer"); c.setEmail("catc-" + UUID.randomUUID() + "@example.com");
        c.setPassword(PASSWORD); c.setRole(UserRole.CUSTOMER); c = userService.create(c);
        FlightFare fare = fareRepository.findByFlight_Id(flight.getId()).stream().filter(FlightFare::isBaseTicket).findFirst().orElseThrow();
        Long seatId = aircraftSeatRepository.findByAircraft_Id(flight.getAircraft().getId()).getFirst().getId();
        bookingService.createBooking(c.getId(), new BookingDtos.CreateRequest(
                List.of(new PassengerDtos.Request("Cat", "Passenger", LocalDate.now().minusYears(30), null, "RO", "+40712345678")),
                List.of(new BookingDtos.ItinerarySelection(flight.getId(), fare.getId(),
                        List.of(new BookingDtos.SegmentSelection(flight.getSegments().getFirst().getId(), List.of(new BookingDtos.SeatSelection(0, seatId)))), addons))));
    }

    private FlightSchedule schedule(Flight flight) {
        FlightSchedule s = new FlightSchedule(); s.setAirline(flight.getAirline()); s.setAircraft(flight.getAircraft());
        s.setOriginAirport(flight.getOriginAirport()); s.setDestinationAirport(flight.getDestinationAirport()); s.setFlightNumber("SC" + CODES.incrementAndGet());
        s.setDepartureTime(LocalTime.of(9, 0)); s.setFirstLegDurationMinutes(90); s.setLayoverMinutes(0); s.setSecondLegDurationMinutes(0);
        s.setRecurrenceType(ScheduleRecurrenceType.DAILY); s.setEffectiveStartDate(LocalDate.now()); s.setActive(false);
        s.setBaseFarePrice(new BigDecimal("80.00")); s.setCurrency("EUR"); s.setPriceVariationPercent(new BigDecimal("20.00"));
        s.setScheduleKey("CATSCHED-" + UUID.randomUUID().toString().substring(0, 12));
        return scheduleRepository.save(s);
    }

    private Flight flight(String currency) {
        String sfx = UUID.randomUUID().toString().replace("-", "").substring(0, 7).toUpperCase();
        Airline airline = new Airline(); airline.setName("Catalog " + sfx); airline.setCode("K" + sfx); airline.setCountry("Romania"); airline = airlineRepository.save(airline);
        Aircraft aircraft = new Aircraft(); aircraft.setAirline(airline); aircraft.setModel("Catalog aircraft");
        aircraft.setRegistrationNumber("K" + UUID.randomUUID().toString().replace("-", "").substring(0, 9).toUpperCase()); aircraft.setTotalSeats(2);
        aircraft = aircraftRepository.save(aircraft);
        for (int i = 1; i <= 2; i++) { AircraftSeat seat = new AircraftSeat(); seat.setAircraft(aircraft); seat.setSeatNumber("K" + i); seat.setCabinClass(CabinClass.ECONOMY); aircraftSeatRepository.save(seat); }
        LocalDateTime departure = LocalDateTime.now(ZoneOffset.UTC).plusDays(10).withSecond(0).withNano(0);
        FlightSegment segment = new FlightSegment(); segment.setSequenceNumber(1); segment.setAirline(airline); segment.setAircraft(aircraft);
        segment.setOriginAirport(airport()); segment.setDestinationAirport(airport()); segment.setFlightNumber("KT" + CODES.incrementAndGet());
        segment.setDepartureTime(departure); segment.setArrivalTime(departure.plusHours(2));
        Flight flight = new Flight(); flight.setSegments(new ArrayList<>(List.of(segment))); flight.setStatus(FlightStatus.SCHEDULED);
        flight = flightService.create(flight);
        FlightFare fare = new FlightFare(); fare.setFareName("Basic"); fare.setPrice(new BigDecimal("100.00")); fare.setCurrency(currency);
        fare.setPersonalItemIncluded(true); fare.setCabinBagIncluded(false); fare.setCheckedBagsIncluded(0); fare.setChangesAllowed(false); fare.setRefundAllowed(false);
        if ("EUR".equals(currency)) fareService.create(flight.getId(), fare);
        else { // DA-2: new fares are EUR only; a non-EUR fare can only be legacy data.
            fare.setFlight(flight); fare.setBaseTicket(true); fareRepository.save(fare);
        }
        return flight;
    }

    private Airport airport() {
        StringBuilder code;
        do {
            int value = CODES.getAndIncrement();
            code = new StringBuilder(3);
            for (int i = 0; i < 3; i++) { code.append((char) ('A' + value % 26)); value /= 26; }
        } while (airportRepository.existsByIataCodeIgnoreCase(code.toString()));
        Airport a = new Airport(); a.setName("Catalog " + code); a.setIataCode(code.toString()); a.setCity("City " + code); a.setCountry("Romania"); a.setTimezone("UTC");
        return airportRepository.save(a);
    }
}
