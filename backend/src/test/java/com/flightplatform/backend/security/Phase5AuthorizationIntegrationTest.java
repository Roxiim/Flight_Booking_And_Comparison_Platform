package com.flightplatform.backend.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.flightplatform.backend.entity.*;
import com.flightplatform.backend.repository.AirportRepository;
import com.flightplatform.backend.service.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.junit.jupiter.api.Assertions.assertEquals;

/** Integration tests deliberately use the real SecurityFilterChain and persisted H2 entities. */
@SpringBootTest
@AutoConfigureMockMvc
class Phase5AuthorizationIntegrationTest {
    private static final String RAW_PASSWORD = "ValidPassword123!";
    private static final AtomicInteger AIRPORT_SEQUENCE = new AtomicInteger((int) (System.nanoTime() % 17_576));

    @Autowired MockMvc mvc;
    private final ObjectMapper objectMapper = new ObjectMapper();
    @Autowired JwtEncoder jwtEncoder;
    @Autowired UserService userService;
    @Autowired AirlineService airlineService;
    @Autowired AircraftService aircraftService;
    @Autowired AirportRepository airportRepository;
    @Autowired com.flightplatform.backend.service.FlightService flightService;
    @Autowired FlightFareService fareService;
    @Autowired BookingService bookingService;

    @Value("${spring.application.name}") String issuer;

    @Test
    void customerCannotReadUpdateOrCancelAnotherCustomersBooking() throws Exception {
        Airline airline = createAirline("booking-owner");
        User owner = createUser(UserRole.CUSTOMER, null);
        User attacker = createUser(UserRole.CUSTOMER, null);
        FlightFare fare = createFare(airline);
        Booking booking = bookingService.createBooking(owner.getId(), List.of(fare.getId()), "EUR");
        String ownerToken = login(owner.getEmail(), RAW_PASSWORD);
        String attackerToken = login(attacker.getEmail(), RAW_PASSWORD);

        mvc.perform(get("/api/v1/bookings/{id}", booking.getId()).header("Authorization", bearer(attackerToken)))
                .andExpect(status().isForbidden());
        mvc.perform(post("/api/v1/bookings/{id}/recalculate-total", booking.getId()).header("Authorization", bearer(attackerToken)))
                .andExpect(status().isForbidden());
        mvc.perform(post("/api/v1/bookings/{id}/cancel", booking.getId()).header("Authorization", bearer(attackerToken)))
                .andExpect(status().isForbidden());

        mvc.perform(get("/api/v1/bookings/{id}", booking.getId()).header("Authorization", bearer(ownerToken)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.booking.status").value("PENDING"));
    }

    @Test
    void airlineAdminCannotReadUpdateOrDeleteExistingAircraftOfAnotherAirline() throws Exception {
        Airline airlineA = createAirline("owner-a");
        Airline airlineB = createAirline("owner-b");
        Aircraft aircraftA = createAircraft(airlineA, "own");
        Aircraft aircraftB = createAircraft(airlineB, "foreign");
        User adminA = createUser(UserRole.AIRLINE_ADMIN, airlineA);
        String token = login(adminA.getEmail(), RAW_PASSWORD);

        mvc.perform(get("/api/v1/aircraft/{id}", aircraftA.getId()).header("Authorization", bearer(token)))
                .andExpect(status().isOk());
        mvc.perform(get("/api/v1/aircraft/{id}", aircraftB.getId()).header("Authorization", bearer(token)))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/aircraft/by-airline/{id}", airlineB.getId()).header("Authorization", bearer(token)))
                .andExpect(status().isForbidden());

        String update = json(Map.of("airlineId", airlineB.getId(), "model", "Updated model",
                "registrationNumber", aircraftB.getRegistrationNumber(), "totalSeats", 120));
        mvc.perform(put("/api/v1/aircraft/{id}", aircraftB.getId()).header("Authorization", bearer(token))
                        .contentType(MediaType.APPLICATION_JSON).content(update))
                .andExpect(status().isForbidden());
        mvc.perform(delete("/api/v1/aircraft/{id}", aircraftB.getId()).header("Authorization", bearer(token)))
                .andExpect(status().isForbidden());

        org.junit.jupiter.api.Assertions.assertEquals("Aircraft foreign", aircraftService.getById(aircraftB.getId()).getModel());
    }

    @Test
    void platformAdminCanUseGlobalAdministrativeEndpoints() throws Exception {
        User platformAdmin = createUser(UserRole.PLATFORM_ADMIN, null);
        String token = login(platformAdmin.getEmail(), RAW_PASSWORD);

        mvc.perform(get("/api/v1/users").header("Authorization", bearer(token)))
                .andExpect(status().isOk()).andExpect(jsonPath("$[?(@.email == '%s')]".formatted(platformAdmin.getEmail())).isNotEmpty());

        String iata = nextIataCode();
        String airport = json(Map.of("name", "Admin-created airport", "iataCode", iata,
                "city", "Test City", "country", "Romania", "timezone", "UTC", "countryCode", "RO"));
        mvc.perform(post("/api/v1/airports").header("Authorization", bearer(token))
                        .contentType(MediaType.APPLICATION_JSON).content(airport))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.iataCode").value(iata));
    }

    @Test
    void invalidPasswordIsRejectedByLoginEndpoint() throws Exception {
        User customer = createUser(UserRole.CUSTOMER, null);
        mvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("email", customer.getEmail(), "password", "WrongPassword123!"))))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void jwtWithInvalidSignatureIsRejectedByRealSecurityFilter() throws Exception {
        User customer = createUser(UserRole.CUSTOMER, null);
        String validToken = login(customer.getEmail(), RAW_PASSWORD);
        String[] parts = validToken.split("\\.");
        String invalidToken = parts[0] + "." + parts[1] + "." + Base64.getUrlEncoder().withoutPadding().encodeToString(new byte[32]);

        mvc.perform(get("/api/v1/users").header("Authorization", bearer(invalidToken)))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void expiredJwtIsRejectedByRealSecurityFilter() throws Exception {
        User customer = createUser(UserRole.CUSTOMER, null);
        Instant now = Instant.now();
        JwtClaimsSet claims = JwtClaimsSet.builder().issuer(issuer).subject(customer.getEmail())
                .issuedAt(now.minusSeconds(3600)).expiresAt(now.minusSeconds(1800))
                .claim("uid", customer.getId()).claim("roles", List.of(UserRole.CUSTOMER.name())).build();
        String expiredToken = jwtEncoder.encode(JwtEncoderParameters.from(
                JwsHeader.with(MacAlgorithm.HS256).build(), claims)).getTokenValue();

        mvc.perform(get("/api/v1/users").header("Authorization", bearer(expiredToken)))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void airlineAdminCannotModifyItineraryWithAnotherAirlineOperatingASegment() throws Exception {
        Airline airlineA = createAirline("segment-a");
        Airline airlineB = createAirline("segment-b");
        Aircraft aircraftA = createAircraft(airlineA, "segment-a");
        Aircraft aircraftB = createAircraft(airlineB, "segment-b");
        Airport origin = createAirport("Origin");
        Airport connection = createAirport("Connection");
        Airport destination = createAirport("Destination");
        LocalDateTime departure = LocalDateTime.now().plusDays(45).withHour(8).withMinute(0).withSecond(0).withNano(0);

        FlightSegment first = segment(1, airlineA, aircraftA, origin, connection, "A100", departure, departure.plusHours(1));
        FlightSegment second = segment(2, airlineB, aircraftB, connection, destination, "B200", departure.plusHours(2), departure.plusHours(3));
        Flight itinerary = new Flight();
        itinerary.setSegments(List.of(first, second));
        itinerary.setStatus(FlightStatus.SCHEDULED);
        itinerary = flightService.create(itinerary);
        User adminA = createUser(UserRole.AIRLINE_ADMIN, airlineA);
        String token = login(adminA.getEmail(), RAW_PASSWORD);

        Map<String, Object> request = Map.of("numberOfStops", 1, "segments", List.of(
                segmentRequest(1, airlineA, aircraftA, origin, connection, "A100", departure, departure.plusHours(1)),
                segmentRequest(2, airlineB, aircraftB, connection, destination, "B200", departure.plusHours(2), departure.plusHours(3))));
        mvc.perform(put("/api/v1/flights/{id}", itinerary.getId()).header("Authorization", bearer(token))
                        .contentType(MediaType.APPLICATION_JSON).content(json(request)))
                .andExpect(status().isForbidden());
        assertEquals(1, flightService.getById(itinerary.getId()).getNumberOfStops());
    }

    private Airline createAirline(String suffix) {
        Airline airline = new Airline();
        airline.setName("Security " + suffix + " " + UUID.randomUUID());
        airline.setCode("T" + UUID.randomUUID().toString().replace("-", "").substring(0, 8).toUpperCase());
        airline.setCountry("Romania");
        return airlineService.create(airline);
    }

    private Aircraft createAircraft(Airline airline, String suffix) {
        Aircraft aircraft = new Aircraft();
        aircraft.setAirline(airline);
        aircraft.setModel("Aircraft " + suffix);
        aircraft.setRegistrationNumber("T" + UUID.randomUUID().toString().replace("-", "").substring(0, 10).toUpperCase());
        aircraft.setTotalSeats(120);
        return aircraftService.create(aircraft);
    }

    private Airport createAirport(String name) {
        Airport airport = new Airport();
        airport.setName(name + " " + UUID.randomUUID());
        airport.setIataCode(nextIataCode());
        airport.setCity("Test City");
        airport.setCountry("Romania");
        airport.setTimezone("Europe/Bucharest");
        return airportRepository.save(airport);
    }

    private FlightFare createFare(Airline airline) {
        Aircraft aircraft = createAircraft(airline, "booking");
        Airport origin = createAirport("Booking Origin");
        Airport destination = createAirport("Booking Destination");
        LocalDateTime departure = LocalDateTime.now().plusDays(30).withHour(9).withMinute(0).withSecond(0).withNano(0);
        FlightSegment direct = segment(1, airline, aircraft, origin, destination, "BK100", departure, departure.plusHours(2));
        Flight flight = new Flight();
        flight.setSegments(List.of(direct));
        flight.setStatus(FlightStatus.SCHEDULED);
        flight = flightService.create(flight);
        FlightFare fare = new FlightFare();
        fare.setFareName("Security test fare"); fare.setPrice(new BigDecimal("125.00")); fare.setCurrency("EUR");
        fare.setPersonalItemIncluded(true); fare.setCabinBagIncluded(true); fare.setCheckedBagsIncluded(1);
        fare.setChangesAllowed(true); fare.setRefundAllowed(false);
        return fareService.create(flight.getId(), fare);
    }

    private User createUser(UserRole role, Airline airline) {
        User user = new User();
        user.setFirstName("Security"); user.setLastName(role.name());
        user.setEmail("phase5-" + UUID.randomUUID() + "@example.com");
        user.setPassword(RAW_PASSWORD); user.setRole(role); user.setAirline(airline);
        return userService.create(user);
    }

    private String login(String email, String password) throws Exception {
        String response = mvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("email", email, "password", password))))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return com.jayway.jsonpath.JsonPath.read(response, "$.accessToken");
    }

    private String json(Object value) throws Exception { return objectMapper.writeValueAsString(value); }

    private static String bearer(String token) { return "Bearer " + token; }

    private static String nextIataCode() {
        int value = AIRPORT_SEQUENCE.getAndIncrement() % (26 * 26 * 26);
        return "" + (char) ('A' + value / (26 * 26)) + (char) ('A' + (value / 26) % 26) + (char) ('A' + value % 26);
    }

    private static FlightSegment segment(int sequence, Airline airline, Aircraft aircraft, Airport origin, Airport destination,
            String number, LocalDateTime departure, LocalDateTime arrival) {
        FlightSegment segment = new FlightSegment();
        segment.setSequenceNumber(sequence); segment.setAirline(airline); segment.setAircraft(aircraft);
        segment.setOriginAirport(origin); segment.setDestinationAirport(destination); segment.setFlightNumber(number);
        segment.setDepartureTime(departure); segment.setArrivalTime(arrival);
        return segment;
    }

    private static Map<String, Object> segmentRequest(int sequence, Airline airline, Aircraft aircraft, Airport origin,
            Airport destination, String number, LocalDateTime departure, LocalDateTime arrival) {
        return Map.of("sequenceNumber", sequence, "airlineId", airline.getId(), "aircraftId", aircraft.getId(),
                "originAirportId", origin.getId(), "destinationAirportId", destination.getId(), "flightNumber", number,
                "departureTime", departure.toString(), "arrivalTime", arrival.toString());
    }
}
