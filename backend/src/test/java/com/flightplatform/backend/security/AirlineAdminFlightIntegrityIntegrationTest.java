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

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Audit 03 (airline admin), group 1: A-01, A-02, A-03 (DA-5/DA-11), A-04 (DA-3), A-06, A-07 (DA-2), A-10, A-14. */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class AirlineAdminFlightIntegrityIntegrationTest {
    private static final String PASSWORD = "ValidPassword123!";
    private static final AtomicInteger CODES = new AtomicInteger(23_000);

    @Autowired MockMvc mvc;
    @Autowired UserService userService;
    @Autowired AirlineRepository airlineRepository;
    @Autowired AircraftRepository aircraftRepository;
    @Autowired AircraftSeatRepository aircraftSeatRepository;
    @Autowired AirportRepository airportRepository;
    @Autowired FlightRepository flightRepository;
    @Autowired FlightFareRepository fareRepository;
    @Autowired FlightFareService fareService;
    @Autowired BookingService bookingService;
    @Autowired PaymentService paymentService;
    private final ObjectMapper json = new ObjectMapper();

    // ---------- A-01 (DA-1 = A): editing the price keeps the fare conditions
    @Test
    void editingThePriceKeepsRefundAndChangeConditions() throws Exception {
        Ctx c = ctx();
        long id = createFlight(c, 72, "120.00");
        FlightFare fare = baseFare(id);
        fare.setRefundAllowed(true); fare.setChangesAllowed(true); fareRepository.saveAndFlush(fare);

        mvc.perform(put("/api/v1/airline-admin/flights/{id}", id).header("Authorization", c.token)
                .contentType(MediaType.APPLICATION_JSON).content(flightBody(c, 72, "135.50", "EUR"))).andExpect(status().isOk());

        FlightFare after = baseFare(id);
        assertEquals(0, new BigDecimal("135.50").compareTo(after.getPrice()));
        assertTrue(after.getRefundAllowed());
        assertTrue(after.getChangesAllowed());
    }

    @Test
    void editingThePriceOfABookedRefundableFlightIsAllowedAndKeepsTheRefund() throws Exception {
        Ctx c = ctx();
        long id = createFlight(c, 72, "120.00");
        FlightFare fare = baseFare(id);
        fare.setRefundAllowed(true); fareRepository.saveAndFlush(fare);
        book(id, fare.getId());

        mvc.perform(put("/api/v1/airline-admin/flights/{id}", id).header("Authorization", c.token)
                .contentType(MediaType.APPLICATION_JSON).content(flightBody(c, 72, "150.00", "EUR"))).andExpect(status().isOk());
        assertTrue(baseFare(id).getRefundAllowed());
    }

    // ---------- A-10: the creation response already contains the base fare
    @Test
    void creationResponseContainsTheBaseFare() throws Exception {
        Ctx c = ctx();
        mvc.perform(post("/api/v1/airline-admin/flights").header("Authorization", c.token)
                        .contentType(MediaType.APPLICATION_JSON).content(flightBody(c, 72, "99.00", "EUR")))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.fares.length()").value(1))
                .andExpect(jsonPath("$.fares[0].baseTicket").value(true))
                .andExpect(jsonPath("$.fares[0].price").value(99.0));
    }

    // ---------- A-02: the base ticket cannot be deleted
    @Test
    void theBaseFareCannotBeDeleted() throws Exception {
        Ctx c = ctx();
        long id = createFlight(c, 72, "120.00");
        Long fareId = baseFare(id).getId();
        // DA-7: only the platform admin reaches the generic endpoint; even there the base ticket stays.
        mvc.perform(delete("/api/v1/flight-fares/{id}", fareId).header("Authorization", login(user(UserRole.PLATFORM_ADMIN, null)))).andExpect(status().isUnprocessableEntity());
        assertTrue(fareRepository.existsById(fareId));
    }

    // ---------- A-03 (DA-5 = A, DA-11 = A): CANCELLED and COMPLETED are final, DELAYED <-> SCHEDULED allowed
    @Test
    void aCancelledFlightCannotBeEditedOrReopened() throws Exception {
        Ctx c = ctx();
        long id = createFlight(c, 72, "120.00");
        mvc.perform(post("/api/v1/airline-admin/flights/{id}/cancel", id).header("Authorization", c.token)).andExpect(status().isOk());

        mvc.perform(put("/api/v1/airline-admin/flights/{id}", id).header("Authorization", c.token)
                .contentType(MediaType.APPLICATION_JSON).content(flightBody(c, 72, "80.00", "EUR"))).andExpect(status().isUnprocessableEntity());
        mvc.perform(put("/api/v1/flights/{id}", id).header("Authorization", login(user(UserRole.PLATFORM_ADMIN, null)))
                .contentType(MediaType.APPLICATION_JSON).content(genericBody(c, 72, "SCHEDULED"))).andExpect(status().isUnprocessableEntity());

        Flight reloaded = flightRepository.findById(id).orElseThrow();
        assertEquals(FlightStatus.CANCELLED, reloaded.getStatus());
        assertEquals(0, new BigDecimal("120.00").compareTo(baseFare(id).getPrice()));
    }

    @Test
    void aCompletedFlightCannotBeReopened() throws Exception {
        Ctx c = ctx();
        long id = createFlight(c, 72, "120.00");
        Flight flight = flightRepository.findById(id).orElseThrow();
        flight.setStatus(FlightStatus.COMPLETED); flightRepository.saveAndFlush(flight);
        mvc.perform(put("/api/v1/flights/{id}", id).header("Authorization", login(user(UserRole.PLATFORM_ADMIN, null)))
                .contentType(MediaType.APPLICATION_JSON).content(genericBody(c, 72, "SCHEDULED"))).andExpect(status().isUnprocessableEntity());
        assertEquals(FlightStatus.COMPLETED, flightRepository.findById(id).orElseThrow().getStatus());
    }

    @Test
    void delayedCanGoBackToScheduled() throws Exception {
        Ctx c = ctx();
        long id = createFlight(c, 72, "120.00");
        String admin = login(user(UserRole.PLATFORM_ADMIN, null));
        mvc.perform(put("/api/v1/flights/{id}", id).header("Authorization", admin).contentType(MediaType.APPLICATION_JSON)
                .content(genericBody(c, 72, "DELAYED"))).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("DELAYED"));
        mvc.perform(put("/api/v1/flights/{id}", id).header("Authorization", admin).contentType(MediaType.APPLICATION_JSON)
                .content(genericBody(c, 72, "SCHEDULED"))).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("SCHEDULED"));
    }

    // ---------- A-04 (DA-3 = A): departures in the past are refused, base price must be > 0
    @Test
    void flightsCannotBeCreatedOrMovedIntoThePast() throws Exception {
        Ctx c = ctx();
        mvc.perform(post("/api/v1/airline-admin/flights").header("Authorization", c.token)
                .contentType(MediaType.APPLICATION_JSON).content(flightBody(c, -48, "120.00", "EUR"))).andExpect(status().isUnprocessableEntity());
        mvc.perform(post("/api/v1/flights").header("Authorization", login(user(UserRole.PLATFORM_ADMIN, null)))
                .contentType(MediaType.APPLICATION_JSON).content(genericBody(c, -48, "SCHEDULED"))).andExpect(status().isUnprocessableEntity());
        long id = createFlight(c, 72, "120.00");
        mvc.perform(put("/api/v1/airline-admin/flights/{id}", id).header("Authorization", c.token)
                .contentType(MediaType.APPLICATION_JSON).content(flightBody(c, -2, "120.00", "EUR"))).andExpect(status().isUnprocessableEntity());
    }

    @Test
    void theBasePriceMustBePositive() throws Exception {
        Ctx c = ctx();
        mvc.perform(post("/api/v1/airline-admin/flights").header("Authorization", c.token)
                .contentType(MediaType.APPLICATION_JSON).content(flightBody(c, 72, "0", "EUR"))).andExpect(status().is4xxClientError());
        long id = createFlight(c, 72, "120.00");
        Long fareId = baseFare(id).getId();
        mvc.perform(put("/api/v1/airline-admin/flights/{id}/fare", id).header("Authorization", c.token)
                .contentType(MediaType.APPLICATION_JSON).content("{\"price\":0}")).andExpect(status().isBadRequest());
        mvc.perform(put("/api/v1/flight-fares/{id}", fareId).header("Authorization", login(user(UserRole.PLATFORM_ADMIN, null)))
                .contentType(MediaType.APPLICATION_JSON).content(fareBody("0", "EUR"))).andExpect(status().isUnprocessableEntity());
    }

    // ---------- A-06: clear errors instead of a generic 409
    @Test
    void circularItinerariesAndOversizedPricesGetClearErrors() throws Exception {
        Ctx c = ctx();
        LocalDateTime dep = LocalDateTime.now(ZoneOffset.UTC).plusHours(72).withSecond(0).withNano(0);
        String circular = json.writeValueAsString(Map.of("basePrice", 100, "currency", "EUR", "segments", List.of(
                segment(c, c.origin, c.destination, dep, dep.plusHours(2)),
                segment(c, c.destination, c.origin, dep.plusHours(3), dep.plusHours(5)))));
        mvc.perform(post("/api/v1/airline-admin/flights").header("Authorization", c.token).contentType(MediaType.APPLICATION_JSON).content(circular))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.message").value("The itinerary origin and final destination must differ"));
        mvc.perform(post("/api/v1/airline-admin/flights").header("Authorization", c.token)
                .contentType(MediaType.APPLICATION_JSON).content(flightBody(c, 72, "1000000000000", "EUR"))).andExpect(status().isBadRequest());
    }

    // ---------- A-07 (DA-2 = A): base fares are priced in EUR only
    @Test
    void baseFaresArePricedInEuroOnly() throws Exception {
        Ctx c = ctx();
        mvc.perform(post("/api/v1/airline-admin/flights").header("Authorization", c.token)
                .contentType(MediaType.APPLICATION_JSON).content(flightBody(c, 72, "120.00", "RON"))).andExpect(status().isUnprocessableEntity());
        long id = createFlight(c, 72, "120.00");
        mvc.perform(put("/api/v1/airline-admin/flights/{id}", id).header("Authorization", c.token)
                .contentType(MediaType.APPLICATION_JSON).content(flightBody(c, 72, "120.00", "USD"))).andExpect(status().isUnprocessableEntity());
        mvc.perform(put("/api/v1/flight-fares/{id}", baseFare(id).getId()).header("Authorization", login(user(UserRole.PLATFORM_ADMIN, null)))
                .contentType(MediaType.APPLICATION_JSON).content(fareBody("120.00", "GBP"))).andExpect(status().isUnprocessableEntity());
        assertEquals("EUR", baseFare(id).getCurrency());
    }

    // ---------- A-14: no add-on pricing on cancelled or departed flights
    @Test
    void addonPricesCannotChangeOnCancelledOrDepartedFlights() throws Exception {
        Ctx c = ctx();
        long cancelled = createFlight(c, 72, "120.00");
        mvc.perform(post("/api/v1/airline-admin/flights/{id}/cancel", cancelled).header("Authorization", c.token)).andExpect(status().isOk());
        String body = json.writeValueAsString(Map.of("addonId", 1, "price", 10, "currency", "EUR"));
        mvc.perform(put("/api/v1/airline-admin/flights/{id}/addon-prices/1", cancelled).header("Authorization", c.token)
                .contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isUnprocessableEntity());
        mvc.perform(post("/api/v1/airline-admin/flights/{id}/addon-prices", cancelled).header("Authorization", c.token)
                .contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isUnprocessableEntity());

        long departed = createFlight(c, 72, "120.00");
        Flight flight = flightRepository.findById(departed).orElseThrow();
        LocalDateTime past = LocalDateTime.now(ZoneOffset.UTC).minusHours(5).withNano(0);
        flight.setDepartureTime(past); flight.setArrivalTime(past.plusHours(2));
        flight.getSegments().getFirst().setDepartureTime(past); flight.getSegments().getFirst().setArrivalTime(past.plusHours(2));
        flightRepository.saveAndFlush(flight);
        mvc.perform(delete("/api/v1/airline-admin/flights/{id}/addon-prices/1", departed).header("Authorization", c.token))
                .andExpect(status().isUnprocessableEntity());
    }

    // ---------- fixtures
    private record Ctx(Airline airline, Aircraft aircraft, Airport origin, Airport destination, String token) { }

    private Ctx ctx() throws Exception {
        String sfx = UUID.randomUUID().toString().replace("-", "").substring(0, 7).toUpperCase();
        Airline airline = new Airline(); airline.setName("Integrity " + sfx); airline.setCode("I" + sfx); airline.setCountry("Romania");
        airline = airlineRepository.save(airline);
        Aircraft aircraft = new Aircraft(); aircraft.setAirline(airline); aircraft.setModel("Integrity aircraft");
        aircraft.setRegistrationNumber("I" + UUID.randomUUID().toString().replace("-", "").substring(0, 9).toUpperCase()); aircraft.setTotalSeats(4);
        aircraft = aircraftRepository.save(aircraft);
        for (int i = 1; i <= 4; i++) { AircraftSeat seat = new AircraftSeat(); seat.setAircraft(aircraft); seat.setSeatNumber("A" + i); seat.setCabinClass(CabinClass.ECONOMY); aircraftSeatRepository.save(seat); }
        return new Ctx(airline, aircraft, airport(), airport(), login(user(UserRole.AIRLINE_ADMIN, airline)));
    }

    private long createFlight(Ctx c, int hoursAhead, String price) throws Exception {
        String body = mvc.perform(post("/api/v1/airline-admin/flights").header("Authorization", c.token)
                        .contentType(MediaType.APPLICATION_JSON).content(flightBody(c, hoursAhead, price, "EUR")))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        return json.readTree(body).get("id").asLong();
    }

    private FlightFare baseFare(long flightId) {
        return fareRepository.findByFlight_Id(flightId).stream().filter(FlightFare::isBaseTicket).findFirst().orElseThrow();
    }

    private Map<String, Object> segment(Ctx c, Airport from, Airport to, LocalDateTime dep, LocalDateTime arr) {
        Map<String, Object> s = new LinkedHashMap<>();
        s.put("aircraftId", c.aircraft.getId()); s.put("originAirportId", from.getId()); s.put("destinationAirportId", to.getId());
        s.put("flightNumber", "IN" + (100 + CODES.incrementAndGet() % 900)); s.put("departureTime", dep.toString()); s.put("arrivalTime", arr.toString());
        return s;
    }

    private String flightBody(Ctx c, int hoursAhead, String price, String currency) throws Exception {
        LocalDateTime dep = LocalDateTime.now(ZoneOffset.UTC).plusHours(hoursAhead).withMinute(0).withSecond(0).withNano(0);
        Map<String, Object> s = segment(c, c.origin, c.destination, dep, dep.plusHours(2));
        s.put("flightNumber", "IN101");
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("segments", List.of(s)); body.put("basePrice", new BigDecimal(price)); body.put("currency", currency);
        return json.writeValueAsString(body);
    }

    private String genericBody(Ctx c, int hoursAhead, String status) throws Exception {
        LocalDateTime dep = LocalDateTime.now(ZoneOffset.UTC).plusHours(hoursAhead).withMinute(0).withSecond(0).withNano(0);
        Map<String, Object> s = new LinkedHashMap<>();
        s.put("sequenceNumber", 1); s.put("airlineId", c.airline.getId()); s.put("aircraftId", c.aircraft.getId());
        s.put("originAirportId", c.origin.getId()); s.put("destinationAirportId", c.destination.getId());
        s.put("flightNumber", "IN101"); s.put("departureTime", dep.toString()); s.put("arrivalTime", dep.plusHours(2).toString());
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("airlineId", c.airline.getId()); body.put("aircraftId", c.aircraft.getId());
        body.put("originAirportId", c.origin.getId()); body.put("destinationAirportId", c.destination.getId());
        body.put("flightNumber", "IN101"); body.put("departureTime", dep.toString()); body.put("arrivalTime", dep.plusHours(2).toString());
        body.put("numberOfStops", 0); body.put("status", status); body.put("segments", List.of(s));
        return json.writeValueAsString(body);
    }

    private String fareBody(String price, String currency) throws Exception {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("fareName", "Base ticket"); body.put("price", new BigDecimal(price)); body.put("currency", currency);
        body.put("personalItemIncluded", true); body.put("cabinBagIncluded", false); body.put("checkedBagsIncluded", 0);
        body.put("changesAllowed", false); body.put("refundAllowed", false);
        return json.writeValueAsString(body);
    }

    private void book(long flightId, Long fareId) {
        Flight flight = flightRepository.findById(flightId).orElseThrow();
        Long seatId = aircraftSeatRepository.findByAircraft_Id(flight.getAircraft().getId()).getFirst().getId();
        Booking booking = bookingService.createBooking(user(UserRole.CUSTOMER, null).getId(), new BookingDtos.CreateRequest(
                List.of(new PassengerDtos.Request("Ops", "Check", LocalDate.now().minusYears(30), null, "RO", "+40712345678")),
                List.of(new BookingDtos.ItinerarySelection(flightId, fareId,
                        List.of(new BookingDtos.SegmentSelection(flight.getSegments().getFirst().getId(), List.of(new BookingDtos.SeatSelection(0, seatId)))), List.of()))));
        Payment payment = paymentService.createPayment(booking.getId(), PaymentMethod.CARD);
        paymentService.processSimulatedPayment(payment.getId(), true);
    }

    private Airport airport() {
        StringBuilder code;
        do {
            int value = CODES.getAndIncrement();
            code = new StringBuilder(3);
            for (int i = 0; i < 3; i++) { code.append((char) ('A' + value % 26)); value /= 26; }
        } while (airportRepository.existsByIataCodeIgnoreCase(code.toString()));
        Airport a = new Airport(); a.setName("Integrity " + code); a.setIataCode(code.toString()); a.setCity("City " + code); a.setCountry("Romania"); a.setTimezone("UTC");
        return airportRepository.save(a);
    }

    private User user(UserRole role, Airline airline) {
        User u = new User(); u.setFirstName("Account"); u.setLastName("Holder"); u.setEmail("aa-" + UUID.randomUUID() + "@example.com"); u.setPassword(PASSWORD);
        u.setRole(role); u.setAirline(airline); return userService.create(u);
    }

    private String login(User user) throws Exception {
        String body = mvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("email", user.getEmail(), "password", PASSWORD))))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        JsonNode node = json.readTree(body);
        return "Bearer " + node.get("accessToken").asText();
    }
}
