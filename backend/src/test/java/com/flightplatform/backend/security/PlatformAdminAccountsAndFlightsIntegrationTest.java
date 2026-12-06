package com.flightplatform.backend.security;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.flightplatform.backend.dto.BookingDtos;
import com.flightplatform.backend.dto.PassengerDtos;
import com.flightplatform.backend.entity.*;
import com.flightplatform.backend.exception.BusinessRuleException;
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

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Audit 02 (platform admin), group 1: T-D13 a/b/c (DD-7), P-04 (DD-5) and P-05. Real security filter, H2. */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class PlatformAdminAccountsAndFlightsIntegrationTest {
    private static final String PASSWORD = "ValidPassword123!";
    private static final AtomicInteger CODES = new AtomicInteger(17_000);

    @Autowired MockMvc mvc;
    @Autowired UserService userService;
    @Autowired UserRepository userRepository;
    @Autowired AirlineRepository airlineRepository;
    @Autowired AircraftRepository aircraftRepository;
    @Autowired AircraftSeatRepository aircraftSeatRepository;
    @Autowired AirportRepository airportRepository;
    @Autowired FlightRepository flightRepository;
    @Autowired FlightFareService fareService;
    @Autowired com.flightplatform.backend.service.FlightService flightService;
    @Autowired BookingService bookingService;
    @Autowired BookingRepository bookingRepository;
    @Autowired PaymentService paymentService;
    @Autowired PaymentRepository paymentRepository;
    private final ObjectMapper json = new ObjectMapper();

    // ---------- T-D13a: role <-> airline coherence
    @Test
    void airlineAdminRequiresAnAirline() throws Exception {
        String admin = login(user(UserRole.PLATFORM_ADMIN, null));
        mvc.perform(post("/api/v1/users").header("Authorization", admin).contentType(MediaType.APPLICATION_JSON)
                .content(userJson(newEmail(), "AIRLINE_ADMIN", null, true, PASSWORD))).andExpect(status().isUnprocessableEntity());
    }

    @Test
    void savingAnAirlineAdminWithoutAirlineIsRejectedAndKeepsTheAirline() throws Exception {
        Airline airline = airline();
        User airlineAdmin = user(UserRole.AIRLINE_ADMIN, airline);
        String admin = login(user(UserRole.PLATFORM_ADMIN, null));
        // P-01: exactly what the old UI sent when the airline list was not loaded.
        mvc.perform(put("/api/v1/users/{id}", airlineAdmin.getId()).header("Authorization", admin).contentType(MediaType.APPLICATION_JSON)
                .content(userJson(airlineAdmin.getEmail(), "AIRLINE_ADMIN", null, true, null))).andExpect(status().isUnprocessableEntity());
        assertEquals(airline.getId(), userRepository.findById(airlineAdmin.getId()).orElseThrow().getAirline().getId());
    }

    @Test
    void customerAndPlatformAdminNeverKeepAnAirline() throws Exception {
        Airline airline = airline();
        String admin = login(user(UserRole.PLATFORM_ADMIN, null));
        mvc.perform(post("/api/v1/users").header("Authorization", admin).contentType(MediaType.APPLICATION_JSON)
                        .content(userJson(newEmail(), "CUSTOMER", airline.getId(), true, PASSWORD)))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.airlineId").doesNotExist());
        mvc.perform(post("/api/v1/users").header("Authorization", admin).contentType(MediaType.APPLICATION_JSON)
                        .content(userJson(newEmail(), "PLATFORM_ADMIN", airline.getId(), true, PASSWORD)))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.airlineId").doesNotExist());
    }

    // ---------- T-D13c (DD-7 = A): no self-suspension or self-demotion
    @Test
    void platformAdminCannotSuspendOrDemoteItself() throws Exception {
        User self = user(UserRole.PLATFORM_ADMIN, null);
        String token = login(self);
        mvc.perform(put("/api/v1/users/{id}", self.getId()).header("Authorization", token).contentType(MediaType.APPLICATION_JSON)
                .content(userJson(self.getEmail(), "PLATFORM_ADMIN", null, false, null))).andExpect(status().isUnprocessableEntity());
        mvc.perform(put("/api/v1/users/{id}", self.getId()).header("Authorization", token).contentType(MediaType.APPLICATION_JSON)
                .content(userJson(self.getEmail(), "CUSTOMER", null, true, null))).andExpect(status().isUnprocessableEntity());
        User reloaded = userRepository.findById(self.getId()).orElseThrow();
        assertEquals(UserRole.PLATFORM_ADMIN, reloaded.getRole());
        assertTrue(reloaded.getActive());
        // Other changes to the own account remain possible.
        mvc.perform(put("/api/v1/users/{id}", self.getId()).header("Authorization", token).contentType(MediaType.APPLICATION_JSON)
                .content(userJson(self.getEmail(), "PLATFORM_ADMIN", null, true, null).replace("\"Account\"", "\"Renamed\""))).andExpect(status().isOk());
    }

    @Test
    void anotherPlatformAdminCanBeSuspendedWhileOneRemains() throws Exception {
        User actor = user(UserRole.PLATFORM_ADMIN, null), other = user(UserRole.PLATFORM_ADMIN, null);
        mvc.perform(put("/api/v1/users/{id}", other.getId()).header("Authorization", login(actor)).contentType(MediaType.APPLICATION_JSON)
                .content(userJson(other.getEmail(), "PLATFORM_ADMIN", null, false, null))).andExpect(status().isOk());
    }

    // ---------- T-D13b: never zero active platform admins
    @Test
    void theLastActivePlatformAdminCannotBeDemotedOrSuspended() {
        User last = user(UserRole.PLATFORM_ADMIN, null);
        userRepository.findAll().stream()
                .filter(u -> u.getRole() == UserRole.PLATFORM_ADMIN && !u.getId().equals(last.getId()) && Boolean.TRUE.equals(u.getActive()))
                .forEach(u -> { u.setActive(false); userRepository.save(u); });
        userRepository.flush();

        assertThrows(BusinessRuleException.class, () -> userService.update(last.getId(), changes(last, UserRole.CUSTOMER, true)));
        assertThrows(BusinessRuleException.class, () -> userService.update(last.getId(), changes(last, UserRole.PLATFORM_ADMIN, false)));
    }

    // ---------- P-04 (DD-5 = A): the airline comes from the database, not from the token
    @Test
    void movedAirlineAdminImmediatelyManagesTheNewAirline() throws Exception {
        Airline first = airline(), second = airline();
        User airlineAdmin = user(UserRole.AIRLINE_ADMIN, first);
        String oldToken = login(airlineAdmin);
        mvc.perform(get("/api/v1/airline-admin/dashboard").header("Authorization", oldToken))
                .andExpect(status().isOk()).andExpect(jsonPath("$.airline.id").value(first.getId()));

        mvc.perform(put("/api/v1/users/{id}", airlineAdmin.getId()).header("Authorization", login(user(UserRole.PLATFORM_ADMIN, null)))
                .contentType(MediaType.APPLICATION_JSON).content(userJson(airlineAdmin.getEmail(), "AIRLINE_ADMIN", second.getId(), true, null)))
                .andExpect(status().isOk());

        mvc.perform(get("/api/v1/airline-admin/dashboard").header("Authorization", oldToken))
                .andExpect(status().isOk()).andExpect(jsonPath("$.airline.id").value(second.getId()));
    }

    // ---------- P-05: editing a flight works; CANCELLED goes through D7; COMPLETED in the future is refused
    @Test
    void flightStatusCanBeChangedThroughTheGenericUpdate() throws Exception {
        Flight flight = flight(72);
        mvc.perform(put("/api/v1/flights/{id}", flight.getId()).header("Authorization", login(user(UserRole.PLATFORM_ADMIN, null)))
                        .contentType(MediaType.APPLICATION_JSON).content(flightJson(flight, "DELAYED")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("DELAYED"));
    }

    @Test
    void cancellingThroughTheGenericUpdateCancelsAndRefundsBookings() throws Exception {
        Flight flight = flight(72);
        Booking booking = paidBooking(flight);

        mvc.perform(put("/api/v1/flights/{id}", flight.getId()).header("Authorization", login(user(UserRole.PLATFORM_ADMIN, null)))
                        .contentType(MediaType.APPLICATION_JSON).content(flightJson(flight, "CANCELLED")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("CANCELLED"));

        assertEquals(BookingStatus.CANCELLED, bookingRepository.findById(booking.getId()).orElseThrow().getStatus());
        assertEquals(PaymentStatus.REFUNDED, paymentRepository.findByBooking_Id(booking.getId()).getFirst().getStatus());
    }

    @Test
    void completedCannotBeSetOnAFutureFlight() throws Exception {
        Flight flight = flight(72);
        mvc.perform(put("/api/v1/flights/{id}", flight.getId()).header("Authorization", login(user(UserRole.PLATFORM_ADMIN, null)))
                .contentType(MediaType.APPLICATION_JSON).content(flightJson(flight, "COMPLETED"))).andExpect(status().isUnprocessableEntity());
        assertEquals(FlightStatus.SCHEDULED, flightRepository.findById(flight.getId()).orElseThrow().getStatus());
    }

    // ---------- fixtures
    private User changes(User base, UserRole role, boolean active) {
        User c = new User(); c.setFirstName(base.getFirstName()); c.setLastName(base.getLastName()); c.setEmail(base.getEmail());
        c.setRole(role); c.setActive(active); return c;
    }

    private String userJson(String email, String role, Long airlineId, boolean active, String password) throws Exception {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("firstName", "Account"); body.put("lastName", "Holder"); body.put("email", email); body.put("password", password);
        body.put("phoneNumber", null); body.put("role", role); body.put("airlineId", airlineId); body.put("active", active);
        return json.writeValueAsString(body);
    }

    private String flightJson(Flight flight, String status) throws Exception {
        FlightSegment s = flight.getSegments().getFirst();
        Map<String, Object> segment = new LinkedHashMap<>();
        segment.put("sequenceNumber", 1); segment.put("airlineId", s.getAirline().getId()); segment.put("aircraftId", s.getAircraft().getId());
        segment.put("originAirportId", s.getOriginAirport().getId()); segment.put("destinationAirportId", s.getDestinationAirport().getId());
        segment.put("flightNumber", s.getFlightNumber()); segment.put("departureTime", s.getDepartureTime().toString()); segment.put("arrivalTime", s.getArrivalTime().toString());
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("airlineId", flight.getAirline().getId()); body.put("aircraftId", flight.getAircraft().getId());
        body.put("originAirportId", flight.getOriginAirport().getId()); body.put("destinationAirportId", flight.getDestinationAirport().getId());
        body.put("flightNumber", flight.getFlightNumber()); body.put("departureTime", flight.getDepartureTime().toString()); body.put("arrivalTime", flight.getArrivalTime().toString());
        body.put("numberOfStops", 0); body.put("status", status); body.put("segments", List.of(segment));
        return json.writeValueAsString(body);
    }

    private Booking paidBooking(Flight flight) {
        FlightFare fare = new FlightFare(); fare.setFareName("Basic"); fare.setPrice(new BigDecimal("100.00")); fare.setCurrency("EUR");
        fare.setPersonalItemIncluded(true); fare.setCabinBagIncluded(false); fare.setCheckedBagsIncluded(0); fare.setChangesAllowed(false); fare.setRefundAllowed(false);
        fare = fareService.create(flight.getId(), fare);
        Long seatId = aircraftSeatRepository.findByAircraft_Id(flight.getAircraft().getId()).getFirst().getId();
        Booking booking = bookingService.createBooking(user(UserRole.CUSTOMER, null).getId(), new BookingDtos.CreateRequest(
                List.of(new PassengerDtos.Request("Ops", "Check", LocalDate.now().minusYears(30), null, "RO", "+40712345678")),
                List.of(new BookingDtos.ItinerarySelection(flight.getId(), fare.getId(),
                        List.of(new BookingDtos.SegmentSelection(flight.getSegments().getFirst().getId(), List.of(new BookingDtos.SeatSelection(0, seatId)))), List.of()))));
        Payment payment = paymentService.createPayment(booking.getId(), PaymentMethod.CARD);
        paymentService.processSimulatedPayment(payment.getId(), true);
        return booking;
    }

    private Flight flight(int hoursAhead) {
        Airline airline = airline();
        Aircraft aircraft = new Aircraft(); aircraft.setAirline(airline); aircraft.setModel("Admin aircraft");
        aircraft.setRegistrationNumber("A" + UUID.randomUUID().toString().replace("-", "").substring(0, 9).toUpperCase()); aircraft.setTotalSeats(4);
        aircraft = aircraftRepository.save(aircraft);
        for (int i = 1; i <= 4; i++) { AircraftSeat seat = new AircraftSeat(); seat.setAircraft(aircraft); seat.setSeatNumber("A" + i); seat.setCabinClass(CabinClass.ECONOMY); aircraftSeatRepository.save(seat); }
        LocalDateTime departure = LocalDateTime.now(ZoneOffset.UTC).plusHours(hoursAhead).withSecond(0).withNano(0);
        FlightSegment segment = new FlightSegment(); segment.setSequenceNumber(1); segment.setAirline(airline); segment.setAircraft(aircraft);
        segment.setOriginAirport(airport()); segment.setDestinationAirport(airport()); segment.setFlightNumber("PA" + CODES.incrementAndGet());
        segment.setDepartureTime(departure); segment.setArrivalTime(departure.plusHours(2));
        Flight flight = new Flight(); flight.setSegments(new ArrayList<>(List.of(segment))); flight.setStatus(FlightStatus.SCHEDULED);
        return flightService.create(flight);
    }

    private Airline airline() {
        String sfx = UUID.randomUUID().toString().replace("-", "").substring(0, 7).toUpperCase();
        Airline a = new Airline(); a.setName("Platform test " + sfx); a.setCode("T" + sfx); a.setCountry("Romania");
        return airlineRepository.save(a);
    }

    private Airport airport() {
        StringBuilder code;
        do {
            int value = CODES.getAndIncrement();
            code = new StringBuilder(3);
            for (int i = 0; i < 3; i++) { code.append((char) ('A' + value % 26)); value /= 26; }
        } while (airportRepository.existsByIataCodeIgnoreCase(code.toString()));
        Airport a = new Airport(); a.setName("Platform " + code); a.setIataCode(code.toString()); a.setCity("City " + code); a.setCountry("Romania"); a.setTimezone("UTC");
        return airportRepository.save(a);
    }

    private User user(UserRole role, Airline airline) {
        User u = new User(); u.setFirstName("Account"); u.setLastName("Holder"); u.setEmail(newEmail()); u.setPassword(PASSWORD);
        u.setRole(role); u.setAirline(airline); return userService.create(u);
    }

    private static String newEmail() { return "pa-" + UUID.randomUUID() + "@example.com"; }

    private String login(User user) throws Exception {
        String body = mvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("email", user.getEmail(), "password", PASSWORD))))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        JsonNode node = json.readTree(body);
        return "Bearer " + node.get("accessToken").asText();
    }
}
