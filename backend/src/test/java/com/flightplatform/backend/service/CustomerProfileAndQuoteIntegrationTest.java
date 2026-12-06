package com.flightplatform.backend.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.flightplatform.backend.entity.*;
import com.flightplatform.backend.repository.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Audit 01 (customer), group 5 backend support: C-09 quote, C-11/C-12 summary fields, T-D2 profile (/users/me). */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class CustomerProfileAndQuoteIntegrationTest {
    private static final String PASSWORD = "ValidPassword123!";
    private static final AtomicInteger CODES = new AtomicInteger(16_000);

    @Autowired MockMvc mvc;
    @Autowired AirlineRepository airlineRepository;
    @Autowired AircraftRepository aircraftRepository;
    @Autowired AircraftSeatRepository aircraftSeatRepository;
    @Autowired AirportRepository airportRepository;
    @Autowired AddonRepository addonRepository;
    @Autowired FlightAddonPriceRepository flightAddonPriceRepository;
    @Autowired BookingRepository bookingRepository;
    @Autowired FlightFareService fareService;
    @Autowired com.flightplatform.backend.service.FlightService flightService;
    @Autowired UserService userService;
    private final ObjectMapper json = new ObjectMapper();

    // ---------- C-09: server-side price breakdown before the booking exists
    @Test
    void quoteReturnsTheSameTotalAsTheBookingWithoutCreatingOne() throws Exception {
        Trip trip = trip(airport("A"), airport("B"), 72);
        AircraftSeat paidSeat = trip.seats.getFirst();
        paidSeat.setAdditionalPrice(new BigDecimal("12.00")); aircraftSeatRepository.save(paidSeat);
        Addon meal = addon(AddonType.SERVICE); offer(trip.flight, meal, "9.50");
        Addon bag = addon(AddonType.BAGGAGE); offer(trip.flight, bag, "23.50");
        String request = bookingJson(trip, List.of(paidSeat.getId(), trip.seats.get(1).getId()),
                List.of(Map.of("addonId", meal.getId(), "passengerIndex", 0, "quantity", 1),
                        Map.of("addonId", bag.getId(), "passengerIndex", 1, "quantity", 2)));
        String token = login(customer());
        long bookingsBefore = bookingRepository.count();

        JsonNode quote = body(mvc.perform(post("/api/v1/bookings/quote").header("Authorization", token)
                .contentType(MediaType.APPLICATION_JSON).content(request)).andExpect(status().isOk()));
        assertEquals(bookingsBefore, bookingRepository.count(), "a quote must not create a booking");
        // 2 x 100 fare + (8 standard + 12 surcharge) + 8 standard seat + 9.50 meal + 2 x 23.50 bag (check-in phase 1)
        assertEquals(0, new BigDecimal("284.50").compareTo(quote.get("total").decimalValue()));
        assertEquals("EUR", quote.get("currency").asText());
        assertTrue(quote.get("lines").size() >= 4);

        JsonNode booking = body(mvc.perform(post("/api/v1/bookings").header("Authorization", token)
                .contentType(MediaType.APPLICATION_JSON).content(request)).andExpect(status().isCreated()));
        assertEquals(0, quote.get("total").decimalValue().compareTo(booking.get("totalPrice").decimalValue()));
    }

    @Test
    void quoteAppliesTheSameRulesAsBooking() throws Exception {
        Trip trip = trip(airport("A"), airport("B"), 72);
        Addon meal = addon(AddonType.SERVICE); offer(trip.flight, meal, "9.50");
        String withoutPassenger = bookingJson(trip, List.of(trip.seats.getFirst().getId()),
                List.of(Map.of("addonId", meal.getId(), "quantity", 1)));
        mvc.perform(post("/api/v1/bookings/quote").header("Authorization", login(customer()))
                .contentType(MediaType.APPLICATION_JSON).content(withoutPassenger)).andExpect(status().isUnprocessableEntity());
    }

    // ---------- C-12 / C-11: the summary says where and when, and whether the airline cancelled it
    @Test
    void bookingSummaryShowsRouteFirstDepartureAndAirlineCancellation() throws Exception {
        Airport otp = airport("O"), clj = airport("C");
        Trip out = trip(otp, clj, 72);
        Trip back = trip(clj, otp, 96);
        User owner = customer(); String token = login(owner);
        String roundTrip = "{\"passengers\":[" + passengerJson() + "],\"itineraries\":[" + itineraryJson(out, out.seats.getFirst().getId(), List.of())
                + "," + itineraryJson(back, back.seats.getFirst().getId(), List.of()) + "]}";
        JsonNode created = body(mvc.perform(post("/api/v1/bookings").header("Authorization", token)
                .contentType(MediaType.APPLICATION_JSON).content(roundTrip)).andExpect(status().isCreated()));
        long id = created.get("id").asLong();

        mvc.perform(get("/api/v1/bookings").header("Authorization", token))
                .andExpect(jsonPath("$[?(@.id == %d)].originIataCode".formatted(id)).value(otp.getIataCode()))
                .andExpect(jsonPath("$[?(@.id == %d)].destinationIataCode".formatted(id)).value(clj.getIataCode()))
                .andExpect(jsonPath("$[?(@.id == %d)].roundTrip".formatted(id)).value(true))
                .andExpect(jsonPath("$[?(@.id == %d)].firstDepartureTime".formatted(id)).value(out.flight.getDepartureTime().format(java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss"))))
                .andExpect(jsonPath("$[?(@.id == %d)].cancelledByAirline".formatted(id)).value(false));

        flightService.cancel(out.flight.getId());
        mvc.perform(get("/api/v1/bookings/{id}", id).header("Authorization", token))
                .andExpect(jsonPath("$.booking.status").value("CANCELLED"))
                .andExpect(jsonPath("$.booking.cancelledByAirline").value(true));
    }

    // ---------- T-D2: profile
    @Test
    void customerReadsAndUpdatesOwnProfileWithoutChangingRole() throws Exception {
        User user = customer(); String token = login(user);
        mvc.perform(get("/api/v1/users/me").header("Authorization", token))
                .andExpect(status().isOk()).andExpect(jsonPath("$.email").value(user.getEmail()));

        String update = json.writeValueAsString(Map.of("firstName", "Renamed", "lastName", "Person", "email", user.getEmail(),
                "phoneNumber", "0040 721 234 567", "role", "PLATFORM_ADMIN", "airlineId", 1));
        mvc.perform(put("/api/v1/users/me").header("Authorization", token).contentType(MediaType.APPLICATION_JSON).content(update))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.user.firstName").value("Renamed"))
                .andExpect(jsonPath("$.user.phoneNumber").value("+40721234567"))
                .andExpect(jsonPath("$.user.role").value("CUSTOMER"))
                .andExpect(jsonPath("$.user.airlineId").doesNotExist());
    }

    @Test
    void emailChangeRequiresCurrentPasswordAndReissuesTheToken() throws Exception {
        User user = customer(); String oldToken = login(user);
        String newEmail = "renamed-" + UUID.randomUUID() + "@example.com";
        Map<String, Object> base = Map.of("firstName", "Mail", "lastName", "Changer", "email", newEmail);

        mvc.perform(put("/api/v1/users/me").header("Authorization", oldToken).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(base))).andExpect(status().isUnprocessableEntity());
        mvc.perform(put("/api/v1/users/me").header("Authorization", oldToken).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(with(base, "currentPassword", "WrongPassword123!")))).andExpect(status().isUnprocessableEntity());

        JsonNode changed = body(mvc.perform(put("/api/v1/users/me").header("Authorization", oldToken).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(with(base, "currentPassword", PASSWORD)))).andExpect(status().isOk()));
        String newToken = "Bearer " + changed.get("accessToken").asText();
        assertEquals(newEmail, changed.get("user").get("email").asText());
        mvc.perform(get("/api/v1/users/me").header("Authorization", newToken)).andExpect(status().isOk())
                .andExpect(jsonPath("$.email").value(newEmail));
        mvc.perform(get("/api/v1/users/me").header("Authorization", oldToken)).andExpect(status().isUnauthorized());
    }

    @Test
    void passwordChangeRequiresCurrentPasswordAndAValidNewPassword() throws Exception {
        User user = customer(); String token = login(user);
        Map<String, Object> base = Map.of("firstName", "Pass", "lastName", "Changer", "email", user.getEmail());
        mvc.perform(put("/api/v1/users/me").header("Authorization", token).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(with(base, "newPassword", "AnotherPassword123!")))).andExpect(status().isUnprocessableEntity());
        mvc.perform(put("/api/v1/users/me").header("Authorization", token).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(with(with(base, "newPassword", "short"), "currentPassword", PASSWORD)))).andExpect(status().is4xxClientError());
        mvc.perform(put("/api/v1/users/me").header("Authorization", token).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(with(with(base, "newPassword", "AnotherPassword123!"), "currentPassword", PASSWORD))))
                .andExpect(status().isOk());
        mvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("email", user.getEmail(), "password", "AnotherPassword123!")))).andExpect(status().isOk());
    }

    @Test
    void profileRejectsInvalidPhoneAndDuplicateEmail() throws Exception {
        User user = customer(); User other = customer(); String token = login(user);
        mvc.perform(put("/api/v1/users/me").header("Authorization", token).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("firstName", "A", "lastName", "B", "email", user.getEmail(), "phoneNumber", "abc"))))
                .andExpect(status().isUnprocessableEntity());
        mvc.perform(put("/api/v1/users/me").header("Authorization", token).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("firstName", "A", "lastName", "B", "email", other.getEmail(), "currentPassword", PASSWORD))))
                .andExpect(status().isConflict());
    }

    @Test
    void profileRequiresAuthentication() throws Exception {
        mvc.perform(get("/api/v1/users/me")).andExpect(status().isUnauthorized());
    }

    // ---------- fixtures
    private record Trip(Flight flight, FlightFare fare, List<AircraftSeat> seats) { }

    private Trip trip(Airport from, Airport to, int hoursAhead) {
        String sfx = UUID.randomUUID().toString().replace("-", "").substring(0, 7).toUpperCase();
        Airline airline = new Airline(); airline.setName("Profile " + sfx); airline.setCode("P" + sfx); airline.setCountry("Romania");
        airline = airlineRepository.save(airline);
        Aircraft aircraft = new Aircraft(); aircraft.setAirline(airline); aircraft.setModel("Profile aircraft");
        aircraft.setRegistrationNumber("P" + UUID.randomUUID().toString().replace("-", "").substring(0, 9).toUpperCase()); aircraft.setTotalSeats(6);
        aircraft = aircraftRepository.save(aircraft);
        for (int i = 1; i <= 6; i++) {
            AircraftSeat seat = new AircraftSeat(); seat.setAircraft(aircraft); seat.setSeatNumber("P" + i); seat.setCabinClass(CabinClass.ECONOMY);
            aircraftSeatRepository.save(seat);
        }
        LocalDateTime departure = LocalDateTime.now(ZoneOffset.UTC).plusHours(hoursAhead).withSecond(0).withNano(0);
        FlightSegment segment = new FlightSegment(); segment.setSequenceNumber(1); segment.setAirline(airline); segment.setAircraft(aircraft);
        segment.setOriginAirport(from); segment.setDestinationAirport(to); segment.setFlightNumber("PF" + CODES.incrementAndGet());
        segment.setDepartureTime(departure); segment.setArrivalTime(departure.plusHours(2));
        Flight flight = new Flight(); flight.setSegments(List.of(segment)); flight.setStatus(FlightStatus.SCHEDULED);
        flight = flightService.create(flight);
        FlightFare fare = new FlightFare(); fare.setFareName("Basic"); fare.setPrice(new BigDecimal("100.00")); fare.setCurrency("EUR");
        fare.setPersonalItemIncluded(true); fare.setCabinBagIncluded(false); fare.setCheckedBagsIncluded(0);
        fare.setChangesAllowed(false); fare.setRefundAllowed(false);
        fare = fareService.create(flight.getId(), fare);
        return new Trip(flight, fare, aircraftSeatRepository.findByAircraft_Id(aircraft.getId()));
    }

    private String bookingJson(Trip trip, List<Long> seatIds, List<Map<String, Object>> addons) throws Exception {
        StringBuilder passengers = new StringBuilder();
        for (int i = 0; i < seatIds.size(); i++) passengers.append(i == 0 ? "" : ",").append(passengerJson());
        StringBuilder seats = new StringBuilder();
        for (int i = 0; i < seatIds.size(); i++) seats.append(i == 0 ? "" : ",").append("{\"passengerIndex\":").append(i).append(",\"aircraftSeatId\":").append(seatIds.get(i)).append("}");
        return "{\"passengers\":[" + passengers + "],\"itineraries\":[{\"flightId\":" + trip.flight.getId() + ",\"fareId\":" + trip.fare.getId()
                + ",\"segments\":[{\"segmentId\":" + trip.flight.getSegments().getFirst().getId() + ",\"seats\":[" + seats + "]}],\"addons\":"
                + json.writeValueAsString(addons) + "}]}";
    }

    private String itineraryJson(Trip trip, Long seatId, List<Map<String, Object>> addons) throws Exception {
        return "{\"flightId\":" + trip.flight.getId() + ",\"fareId\":" + trip.fare.getId() + ",\"segments\":[{\"segmentId\":"
                + trip.flight.getSegments().getFirst().getId() + ",\"seats\":[{\"passengerIndex\":0,\"aircraftSeatId\":" + seatId + "}]}],\"addons\":"
                + json.writeValueAsString(addons) + "}";
    }

    private static String passengerJson() {
        return "{\"firstName\":\"Quote\",\"lastName\":\"Person\",\"dateOfBirth\":\"1990-01-01\",\"phoneNumber\":\"+40712345678\"}";
    }

    private Addon addon(AddonType type) {
        Addon a = new Addon(); a.setName("Quote add-on " + UUID.randomUUID()); a.setDescription("quote"); a.setAddonType(type);
        a.setPrice(new BigDecimal("1.00")); a.setCurrency("EUR");
        return addonRepository.save(a);
    }

    private void offer(Flight flight, Addon addon, String price) {
        FlightAddonPrice o = new FlightAddonPrice(); o.setFlight(flight); o.setAddon(addon); o.setPrice(new BigDecimal(price)); o.setCurrency("EUR");
        flightAddonPriceRepository.save(o);
    }

    private Airport airport(String prefix) {
        StringBuilder code;
        do {
            int value = CODES.getAndIncrement();
            code = new StringBuilder(3);
            for (int i = 0; i < 3; i++) { code.append((char) ('A' + value % 26)); value /= 26; }
        } while (airportRepository.existsByIataCodeIgnoreCase(code.toString()));
        Airport a = new Airport(); a.setName("Profile " + prefix + code); a.setIataCode(code.toString());
        a.setCity("City " + code); a.setCountry("Romania"); a.setTimezone("UTC");
        return airportRepository.save(a);
    }

    private User customer() {
        User u = new User(); u.setFirstName("Profile"); u.setLastName("Customer");
        u.setEmail("profile-" + UUID.randomUUID() + "@example.com"); u.setPassword(PASSWORD); u.setRole(UserRole.CUSTOMER);
        return userService.create(u);
    }

    private String login(User user) throws Exception {
        JsonNode body = body(mvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("email", user.getEmail(), "password", PASSWORD)))).andExpect(status().isOk()));
        return "Bearer " + body.get("accessToken").asText();
    }

    private JsonNode body(org.springframework.test.web.servlet.ResultActions result) throws Exception {
        return json.readTree(result.andReturn().getResponse().getContentAsString());
    }

    private static Map<String, Object> with(Map<String, Object> base, String key, Object value) {
        var copy = new java.util.HashMap<>(base); copy.put(key, value); return copy;
    }
}
