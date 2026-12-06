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

/** Audit 02 (platform admin), group 3: P-13 … P-20. Real security filter, H2. */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class PlatformAdminDirectoryIntegrationTest {
    private static final String PASSWORD = "ValidPassword123!";
    private static final AtomicInteger CODES = new AtomicInteger(21_000);

    @Autowired MockMvc mvc;
    @Autowired UserService userService;
    @Autowired AirlineRepository airlineRepository;
    @Autowired AircraftRepository aircraftRepository;
    @Autowired AircraftSeatRepository aircraftSeatRepository;
    @Autowired AirportRepository airportRepository;
    @Autowired FlightRepository flightRepository;
    @Autowired FlightSegmentRepository flightSegmentRepository;
    @Autowired FlightFareService fareService;
    @Autowired com.flightplatform.backend.service.FlightService flightService;
    @Autowired BookingService bookingService;
    @Autowired jakarta.persistence.EntityManagerFactory entityManagerFactory;
    private final ObjectMapper json = new ObjectMapper();

    // ---------- P-13: the own email is changed only through /users/me (which re-issues the token)
    @Test
    void platformAdminCannotChangeItsOwnEmailThroughTheUserDirectory() throws Exception {
        User self = user(UserRole.PLATFORM_ADMIN, null);
        String token = login(self);
        mvc.perform(put("/api/v1/users/{id}", self.getId()).header("Authorization", token).contentType(MediaType.APPLICATION_JSON)
                .content(userJson("renamed-" + UUID.randomUUID() + "@example.com", "PLATFORM_ADMIN", null)))
                .andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.message").value(containsString("profile")));
        mvc.perform(put("/api/v1/users/{id}", self.getId()).header("Authorization", token).contentType(MediaType.APPLICATION_JSON)
                .content(userJson(self.getEmail(), "PLATFORM_ADMIN", null))).andExpect(status().isOk());
        User other = user(UserRole.CUSTOMER, null);
        mvc.perform(put("/api/v1/users/{id}", other.getId()).header("Authorization", token).contentType(MediaType.APPLICATION_JSON)
                .content(userJson("other-" + UUID.randomUUID() + "@example.com", "CUSTOMER", null))).andExpect(status().isOk());
    }

    // ---------- P-14: unsupported method / unknown route are not server errors
    @Test
    void unsupportedMethodAndUnknownRouteAreClientErrors() throws Exception {
        String token = login(user(UserRole.PLATFORM_ADMIN, null));
        mvc.perform(delete("/api/v1/airports/1").header("Authorization", token)).andExpect(status().isMethodNotAllowed());
        mvc.perform(get("/api/v1/platform-admin/does-not-exist").header("Authorization", token)).andExpect(status().isNotFound());
    }

    // ---------- P-15: airline code and website formats
    @Test
    void airlineCodeAndWebsiteAreValidated() throws Exception {
        String token = login(user(UserRole.PLATFORM_ADMIN, null));
        mvc.perform(post("/api/v1/airlines").header("Authorization", token).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("name", "Symbols", "code", "<b>", "country", "RO")))).andExpect(status().isUnprocessableEntity());
        mvc.perform(post("/api/v1/airlines").header("Authorization", token).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("name", "Script", "code", "Q9", "country", "RO", "website", "javascript:alert(1)")))).andExpect(status().isUnprocessableEntity());
        String code = "Z" + (char) ('A' + CODES.getAndIncrement() % 26);
        mvc.perform(post("/api/v1/airlines").header("Authorization", token).contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("name", "Valid " + UUID.randomUUID(), "code", code.toLowerCase(), "country", "RO", "website", "https://example.com"))))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.code").value(code));
    }

    // ---------- P-16 (DD-6 = B): upcoming / past filter for the flight list
    @Test
    void flightListFiltersUpcomingAndPastFlights() throws Exception {
        Airline airline = airline();
        Flight future = flight(airline, 48), past = flight(airline, 48);
        LocalDateTime then = LocalDateTime.now(ZoneOffset.UTC).minusDays(2);
        past.setDepartureTime(then); past.setArrivalTime(then.plusHours(2)); flightRepository.saveAndFlush(past);
        String token = login(user(UserRole.PLATFORM_ADMIN, null));
        mvc.perform(get("/api/v1/platform-admin/flights?airlineId={a}&departure=UPCOMING", airline.getId()).header("Authorization", token))
                .andExpect(status().isOk()).andExpect(jsonPath("$.flights.content[*].id", contains(future.getId().intValue())));
        mvc.perform(get("/api/v1/platform-admin/flights?airlineId={a}&departure=PAST", airline.getId()).header("Authorization", token))
                .andExpect(status().isOk()).andExpect(jsonPath("$.flights.content[*].id", contains(past.getId().intValue())));
    }

    // ---------- P-17: paginated user directory with server-side filters
    @Test
    void userDirectoryIsPaginatedAndFilteredOnTheServer() throws Exception {
        String marker = "dir" + UUID.randomUUID().toString().substring(0, 6);
        for (int i = 0; i < 3; i++) { User u = new User(); u.setFirstName(marker); u.setLastName("User" + i); u.setEmail(marker + i + "@example.com"); u.setPassword(PASSWORD); u.setRole(UserRole.CUSTOMER); userService.create(u); }
        String token = login(user(UserRole.PLATFORM_ADMIN, null));
        mvc.perform(get("/api/v1/platform-admin/users?search={s}&role=CUSTOMER&page=0&size=2", marker).header("Authorization", token))
                .andExpect(status().isOk()).andExpect(jsonPath("$.content.length()").value(2)).andExpect(jsonPath("$.totalElements").value(3));
        mvc.perform(get("/api/v1/platform-admin/users?search={s}&role=AIRLINE_ADMIN", marker).header("Authorization", token))
                .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(0));
        mvc.perform(get("/api/v1/platform-admin/users?size=500").header("Authorization", token)).andExpect(status().isUnprocessableEntity());
    }

    // ---------- P-18: the bookings list does not run queries per row
    @Test
    void bookingListUsesAFixedNumberOfQueries() throws Exception {
        Airline airline = airline();
        for (int i = 0; i < 6; i++) book(flight(airline, 72));
        String token = login(user(UserRole.PLATFORM_ADMIN, null));
        org.hibernate.stat.Statistics stats = entityManagerFactory.unwrap(org.hibernate.SessionFactory.class).getStatistics();
        stats.setStatisticsEnabled(true); stats.clear();
        mvc.perform(get("/api/v1/platform-admin/bookings?size=20").header("Authorization", token)).andExpect(status().isOk());
        long statements = stats.getPrepareStatementCount();
        stats.setStatisticsEnabled(false);
        assertTrue(statements <= 8, "bookings page ran " + statements + " SQL statements");
    }

    // ---------- P-19 (DD-4 = A): the timezone of an airport with future flights is locked
    @Test
    void timezoneOfAnAirportWithFutureFlightsCannotChange() throws Exception {
        Flight flight = flight(airline(), 48);
        Airport used = flight.getOriginAirport();
        Airport unused = airport();
        String token = login(user(UserRole.PLATFORM_ADMIN, null));
        mvc.perform(put("/api/v1/airports/{id}", used.getId()).header("Authorization", token).contentType(MediaType.APPLICATION_JSON)
                .content(airportJson(used, "Europe/Paris"))).andExpect(status().isUnprocessableEntity());
        mvc.perform(put("/api/v1/airports/{id}", used.getId()).header("Authorization", token).contentType(MediaType.APPLICATION_JSON)
                .content(airportJson(used, used.getTimezone()).replace(used.getName(), "Renamed airport"))).andExpect(status().isOk());
        mvc.perform(put("/api/v1/airports/{id}", unused.getId()).header("Authorization", token).contentType(MediaType.APPLICATION_JSON)
                .content(airportJson(unused, "Europe/Paris"))).andExpect(status().isOk()).andExpect(jsonPath("$.timezone").value("Europe/Paris"));
    }

    // ---------- P-20: catalog add-on names are unique (case-insensitive)
    @Test
    void addonNamesAreUnique() throws Exception {
        String token = login(user(UserRole.PLATFORM_ADMIN, null));
        String name = "Unique add-on " + UUID.randomUUID();
        mvc.perform(post("/api/v1/addons").header("Authorization", token).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("name", name, "price", 5)))).andExpect(status().isCreated());
        mvc.perform(post("/api/v1/addons").header("Authorization", token).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("name", name.toUpperCase(), "price", 6)))).andExpect(status().isConflict());
    }

    // ---------- fixtures
    private String userJson(String email, String role, Long airlineId) throws Exception {
        Map<String, Object> b = new LinkedHashMap<>();
        b.put("firstName", "Dir"); b.put("lastName", "User"); b.put("email", email); b.put("password", null); b.put("phoneNumber", null);
        b.put("role", role); b.put("airlineId", airlineId); b.put("active", true);
        return json.writeValueAsString(b);
    }

    private String airportJson(Airport a, String timezone) throws Exception {
        Map<String, Object> b = new LinkedHashMap<>();
        b.put("name", a.getName()); b.put("iataCode", a.getIataCode()); b.put("city", a.getCity()); b.put("country", a.getCountry()); b.put("timezone", timezone); b.put("countryCode", "RO");
        return json.writeValueAsString(b);
    }

    private void book(Flight flight) {
        FlightFare fare = new FlightFare(); fare.setFareName("Basic"); fare.setPrice(new BigDecimal("100.00")); fare.setCurrency("EUR");
        fare.setPersonalItemIncluded(true); fare.setCabinBagIncluded(false); fare.setCheckedBagsIncluded(0); fare.setChangesAllowed(false); fare.setRefundAllowed(false);
        fare = fareService.create(flight.getId(), fare);
        Long seat = aircraftSeatRepository.findByAircraft_Id(flight.getAircraft().getId()).getFirst().getId();
        bookingService.createBooking(user(UserRole.CUSTOMER, null).getId(), new BookingDtos.CreateRequest(
                List.of(new PassengerDtos.Request("Dir", "Passenger", LocalDate.now().minusYears(30), null, "RO", "+40712345678")),
                List.of(new BookingDtos.ItinerarySelection(flight.getId(), fare.getId(),
                        List.of(new BookingDtos.SegmentSelection(flight.getSegments().getFirst().getId(), List.of(new BookingDtos.SeatSelection(0, seat)))), List.of()))));
    }

    private Flight flight(Airline airline, int hoursAhead) {
        Aircraft aircraft = new Aircraft(); aircraft.setAirline(airline); aircraft.setModel("Directory aircraft");
        aircraft.setRegistrationNumber("D" + UUID.randomUUID().toString().replace("-", "").substring(0, 9).toUpperCase()); aircraft.setTotalSeats(2);
        aircraft = aircraftRepository.save(aircraft);
        for (int i = 1; i <= 2; i++) { AircraftSeat seat = new AircraftSeat(); seat.setAircraft(aircraft); seat.setSeatNumber("D" + i); seat.setCabinClass(CabinClass.ECONOMY); aircraftSeatRepository.save(seat); }
        LocalDateTime departure = LocalDateTime.now(ZoneOffset.UTC).plusHours(hoursAhead).withSecond(0).withNano(0);
        FlightSegment segment = new FlightSegment(); segment.setSequenceNumber(1); segment.setAirline(airline); segment.setAircraft(aircraft);
        segment.setOriginAirport(airport()); segment.setDestinationAirport(airport()); segment.setFlightNumber("DR" + CODES.incrementAndGet());
        segment.setDepartureTime(departure); segment.setArrivalTime(departure.plusHours(2));
        Flight flight = new Flight(); flight.setSegments(new ArrayList<>(List.of(segment))); flight.setStatus(FlightStatus.SCHEDULED);
        return flightService.create(flight);
    }

    private Airline airline() {
        String sfx = UUID.randomUUID().toString().replace("-", "").substring(0, 7).toUpperCase();
        Airline a = new Airline(); a.setName("Directory " + sfx); a.setCode("D" + sfx); a.setCountry("Romania");
        return airlineRepository.save(a);
    }

    private Airport airport() {
        StringBuilder code;
        do {
            int value = CODES.getAndIncrement();
            code = new StringBuilder(3);
            for (int i = 0; i < 3; i++) { code.append((char) ('A' + value % 26)); value /= 26; }
        } while (airportRepository.existsByIataCodeIgnoreCase(code.toString()));
        Airport a = new Airport(); a.setName("Directory " + code); a.setIataCode(code.toString()); a.setCity("City " + code); a.setCountry("Romania"); a.setTimezone("UTC");
        return airportRepository.save(a);
    }

    private User user(UserRole role, Airline airline) {
        User u = new User(); u.setFirstName("Dir"); u.setLastName("User"); u.setEmail("dir-" + UUID.randomUUID() + "@example.com"); u.setPassword(PASSWORD);
        u.setRole(role); u.setAirline(airline); return userService.create(u);
    }

    private String login(User user) throws Exception {
        String body = mvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("email", user.getEmail(), "password", PASSWORD)))).andReturn().getResponse().getContentAsString();
        JsonNode node = json.readTree(body);
        return "Bearer " + node.get("accessToken").asText();
    }
}
