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
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.*;
import java.time.temporal.TemporalAdjusters;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;

import static org.hamcrest.Matchers.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Audit 03 (airline admin), group 5: M-3 / D12 — recurring schedules managed by the airline admin.
 * The horizon is one year here so that both daylight-saving switches can be generated.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
@TestPropertySource(properties = "flight.schedules.horizon-days=365")
class AirlineScheduleIntegrationTest {
    private static final String PASSWORD = "ValidPassword123!";
    private static final String BASE = "/api/v1/airline-admin/schedules";
    private static final AtomicInteger CODES = new AtomicInteger(47_000);

    @Autowired MockMvc mvc;
    @Autowired UserService userService;
    @Autowired AirlineRepository airlineRepository;
    @Autowired AircraftRepository aircraftRepository;
    @Autowired AircraftSeatRepository aircraftSeatRepository;
    @Autowired AirportRepository airportRepository;
    @Autowired FlightRepository flightRepository;
    @Autowired FlightScheduleRepository scheduleRepository;
    @Autowired BookingRepository bookingRepository;
    @Autowired BookingService bookingService;
    @Autowired FlightFareService fareService;
    @Autowired jakarta.persistence.EntityManager entityManager;
    private final ObjectMapper json = new ObjectMapper();

    // ---------- create + generate, list, detail
    @Test
    void creatingAScheduleGeneratesItsFlightsAndTheListCountsThem() throws Exception {
        Ctx c = ctx();
        LocalDate start = today().plusDays(1), end = start.plusDays(41);
        Map<String, Object> body = request(c, r -> { r.put("effectiveStartDate", start.toString()); r.put("effectiveEndDate", end.toString()); });
        long expected = start.datesUntil(end.plusDays(1)).filter(d -> d.getDayOfWeek() == DayOfWeek.MONDAY || d.getDayOfWeek() == DayOfWeek.THURSDAY).count();

        mvc.perform(post(BASE + "/preview").header("Authorization", c.token).contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("action", "SAVE", "schedule", body))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.created").value((int) expected))
                .andExpect(jsonPath("$.nextDates.length()").value(10));
        JsonNode created = create(c, body);
        assertEquals(expected, created.at("/impact/created").asLong());
        long id = created.at("/schedule/schedule/id").asLong();
        assertEquals(expected, flightRepository.countBySchedule_Id(id));
        assertEquals(c.adminName, created.at("/schedule/schedule/createdBy").asText());

        mvc.perform(get(BASE).header("Authorization", c.token)).andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].upcomingFlights").value((int) expected))
                .andExpect(jsonPath("$.content[0].bookedFlights").value(0))
                .andExpect(jsonPath("$.content[0].editable").value(true));
        mvc.perform(get(BASE).param("search", c.origin.getIataCode().toLowerCase()).header("Authorization", c.token))
                .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(1));
        mvc.perform(get(BASE).param("active", "false").header("Authorization", c.token))
                .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(0));
        mvc.perform(get(BASE + "/" + id).header("Authorization", c.token)).andExpect(status().isOk())
                .andExpect(jsonPath("$.schedule.flightNumber").value(body.get("flightNumber")))
                .andExpect(jsonPath("$.nextDates[0]").value(firstOperatingDate(start).toString()));
        mvc.perform(get(BASE).param("size", "500").header("Authorization", c.token)).andExpect(status().isUnprocessableEntity());
    }

    @Test
    void aConnectingScheduleGeneratesTwoLegsOperatedByTheOwnAirline() throws Exception {
        Ctx c = ctx();
        Airport hub = airport("UTC");
        Aircraft second = aircraft(c.airline, 4);
        JsonNode created = create(c, request(c, r -> {
            r.put("connectionAirportId", hub.getId()); r.put("connectionAircraftId", second.getId());
            r.put("connectionFlightNumber", "CN" + (100 + CODES.incrementAndGet() % 9000));
            r.put("layoverMinutes", 60); r.put("secondLegDurationMinutes", 75);
        }));
        long id = created.at("/schedule/schedule/id").asLong();
        Flight flight = flights(id).getFirst();
        assertEquals(2, flight.getSegments().size());
        assertEquals(1, flight.getNumberOfStops());
        assertEquals(c.airline.getId(), flight.getSegments().get(1).getAirline().getId());
        assertEquals(second.getId(), flight.getSegments().get(1).getAircraft().getId());
        assertEquals(flight.getSegments().get(0).getArrivalTime().plusMinutes(60), flight.getSegments().get(1).getDepartureTime());
    }

    // ---------- isolation
    @Test
    void anotherAirlinesSchedulesAreInvisible() throws Exception {
        Ctx c = ctx(), other = ctx();
        long id = create(c, request(c, r -> { })).at("/schedule/schedule/id").asLong();
        JsonNode mine = mvc.perform(get(BASE + "/" + id).header("Authorization", c.token)).andReturn().getResponse().getContentAsString().transform(this::read);

        mvc.perform(get(BASE).header("Authorization", other.token)).andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(0));
        mvc.perform(get(BASE + "/" + id).header("Authorization", other.token)).andExpect(status().isNotFound());
        mvc.perform(post(BASE + "/" + id + "/deactivate").header("Authorization", other.token)).andExpect(status().isNotFound());
        mvc.perform(post(BASE + "/" + id + "/activate").header("Authorization", other.token)).andExpect(status().isNotFound());
        Map<String, Object> body = request(other, r -> r.put("version", mine.at("/schedule/version").asLong()));
        mvc.perform(put(BASE + "/" + id).header("Authorization", other.token).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body)))
                .andExpect(status().isNotFound());
        mvc.perform(post(BASE + "/preview").header("Authorization", other.token).contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("scheduleId", id, "action", "DEACTIVATE")))).andExpect(status().isNotFound());
        // Using another airline's aircraft is refused as if it did not exist.
        mvc.perform(post(BASE).header("Authorization", other.token).contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(request(other, r -> r.put("aircraftId", c.aircraft.getId())))))
                .andExpect(status().isNotFound());
        // Customers cannot reach the API.
        mvc.perform(get(BASE).header("Authorization", login(user(UserRole.CUSTOMER, null)))).andExpect(status().isForbidden());
        // The body cannot choose the airline or the key: unknown fields are ignored and the schedule belongs to the caller.
        Map<String, Object> sneaky = request(other, r -> { r.put("airlineId", c.airline.getId()); r.put("scheduleKey", "HACK"); });
        long otherId = create(other, sneaky).at("/schedule/schedule/id").asLong();
        assertEquals(other.airline.getId(), scheduleRepository.findById(otherId).orElseThrow().getAirline().getId());
        assertNotEquals("HACK", scheduleRepository.findById(otherId).orElseThrow().getScheduleKey());
    }

    // ---------- validations
    @Test
    void invalidSchedulesAreRefused() throws Exception {
        Ctx c = ctx();
        Airport hub = airport("UTC");
        Aircraft noSeats = aircraft(c.airline, 0);
        LocalDate start = today().plusDays(1);
        List<Consumer<Map<String, Object>>> unprocessable = List.of(
                r -> r.put("destinationAirportId", c.origin.getId()),
                r -> { r.put("connectionAirportId", c.origin.getId()); r.put("connectionAircraftId", c.aircraft.getId()); r.put("connectionFlightNumber", "CX101"); r.put("layoverMinutes", 60); r.put("secondLegDurationMinutes", 60); },
                r -> { r.put("connectionAirportId", hub.getId()); r.put("connectionFlightNumber", "CX102"); r.put("layoverMinutes", 60); r.put("secondLegDurationMinutes", 60); },
                r -> { r.put("connectionAirportId", hub.getId()); r.put("connectionAircraftId", c.aircraft.getId()); r.put("connectionFlightNumber", "CX103"); r.put("layoverMinutes", 29); r.put("secondLegDurationMinutes", 60); },
                r -> { r.put("connectionAirportId", hub.getId()); r.put("connectionAircraftId", c.aircraft.getId()); r.put("connectionFlightNumber", "CX104"); r.put("layoverMinutes", 1441); r.put("secondLegDurationMinutes", 60); },
                r -> { r.put("connectionAirportId", hub.getId()); r.put("connectionAircraftId", c.aircraft.getId()); r.put("connectionFlightNumber", r.get("flightNumber")); r.put("layoverMinutes", 60); r.put("secondLegDurationMinutes", 60); },
                r -> r.put("layoverMinutes", 60), // connection details without a connection airport
                r -> r.put("firstLegDurationMinutes", 19),
                r -> r.put("firstLegDurationMinutes", 1201),
                r -> r.put("aircraftId", noSeats.getId()),
                r -> r.put("operatingDays", List.of()),
                r -> { r.put("recurrenceType", "INTERVAL"); r.put("recurrenceIntervalDays", 0); },
                r -> { r.put("recurrenceType", "INTERVAL"); r.put("recurrenceIntervalDays", 31); },
                r -> r.put("effectiveStartDate", today().minusDays(1).toString()),
                r -> r.put("effectiveEndDate", start.minusDays(1).toString()),
                r -> r.put("effectiveEndDate", start.plusYears(1).plusDays(1).toString()),
                r -> r.put("currency", "USD"),
                r -> r.put("flightNumber", "TOOLONG12345"),
                r -> r.put("flightNumber", "R1"));
        for (int i = 0; i < unprocessable.size(); i++) {
            int index = i;
            mvc.perform(post(BASE).header("Authorization", c.token).contentType(MediaType.APPLICATION_JSON)
                            .content(json.writeValueAsString(request(c, unprocessable.get(i)))))
                    .andExpect(result -> assertEquals(422, result.getResponse().getStatus(), "case " + index + ": " + result.getResponse().getContentAsString()));
        }
        for (Consumer<Map<String, Object>> invalid : List.<Consumer<Map<String, Object>>>of(
                r -> r.put("priceVariationPercent", 51), r -> r.put("baseFarePrice", 0), r -> r.remove("departureTime"))) {
            mvc.perform(post(BASE).header("Authorization", c.token).contentType(MediaType.APPLICATION_JSON)
                    .content(json.writeValueAsString(request(c, invalid)))).andExpect(status().isBadRequest());
        }
        // A flight number is used by one active schedule at a time (overlapping validity) ...
        Map<String, Object> first = request(c, r -> r.put("effectiveEndDate", start.plusDays(30).toString()));
        create(c, first);
        Map<String, Object> clash = request(c, r -> { r.put("flightNumber", first.get("flightNumber")); r.put("effectiveStartDate", start.plusDays(30).toString()); r.put("effectiveEndDate", start.plusDays(60).toString()); });
        mvc.perform(post(BASE).header("Authorization", c.token).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(clash)))
                .andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.message", containsString("already used")));
        // ... but can be reused after the first one ends.
        Map<String, Object> later = request(c, r -> { r.put("flightNumber", first.get("flightNumber")); r.put("effectiveStartDate", start.plusDays(31).toString()); r.put("effectiveEndDate", start.plusDays(60).toString()); });
        create(c, later);
        assertEquals(2, scheduleRepository.findByAirline_IdAndActiveTrue(c.airline.getId()).stream().filter(s -> s.getFlightNumber().equals(first.get("flightNumber"))).count());
    }

    @Test
    void routeAndNumbersAreFixedAndStaleVersionsAreRejected() throws Exception {
        Ctx c = ctx();
        Map<String, Object> body = request(c, r -> { });
        JsonNode created = create(c, body);
        long id = created.at("/schedule/schedule/id").asLong();
        long version = created.at("/schedule/schedule/version").asLong();
        body.put("version", version);
        Map<String, Object> renumbered = new LinkedHashMap<>(body); renumbered.put("flightNumber", "ZZ" + (100 + CODES.incrementAndGet() % 9000));
        update(c, id, renumbered).andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.message", containsString("cannot change")));
        Map<String, Object> rerouted = new LinkedHashMap<>(body); rerouted.put("destinationAirportId", airport("UTC").getId());
        update(c, id, rerouted).andExpect(status().isUnprocessableEntity());

        body.put("departureTime", "11:15");
        update(c, id, body).andExpect(status().isOk()).andExpect(jsonPath("$.schedule.schedule.version").value((int) version + 1));
        flushAndClear();
        mvc.perform(get(BASE + "/" + id).header("Authorization", c.token)).andExpect(jsonPath("$.schedule.version").value((int) version + 1));
        body.put("departureTime", "12:30"); // still the old version: someone else saved meanwhile
        update(c, id, body).andExpect(status().isConflict());
        Map<String, Object> missing = new LinkedHashMap<>(body); missing.remove("version");
        update(c, id, missing).andExpect(status().isConflict());
    }

    // ---------- sync rules
    @Test
    void aTimeChangeUpdatesFreeFlightsInPlaceAndKeepsBookedAndDetachedOnes() throws Exception {
        Ctx c = ctx();
        Map<String, Object> body = request(c, r -> { });
        JsonNode created = create(c, body);
        long id = created.at("/schedule/schedule/id").asLong();
        List<Flight> flights = flights(id);
        int total = flights.size();
        Flight booked = flights.get(1), detached = flights.get(2), free = flights.get(3);
        BigDecimal freePrice = baseFare(free).getPrice();
        book(booked);
        editPriceByHand(detached, new BigDecimal("333.00"));
        flushAndClear();
        assertTrue(flightRepository.findById(detached.getId()).orElseThrow().isScheduleDetached(), "a manual edit detaches the flight");

        body.put("version", created.at("/schedule/schedule/version").asLong());
        body.put("departureTime", "14:45");
        preview(c, Map.of("scheduleId", id, "action", "SAVE", "schedule", body))
                .andExpect(jsonPath("$.updated").value(total - 2)).andExpect(jsonPath("$.kept").value(2))
                .andExpect(jsonPath("$.removed").value(0)).andExpect(jsonPath("$.created").value(0));
        update(c, id, body).andExpect(status().isOk())
                .andExpect(jsonPath("$.impact.updated").value(total - 2)).andExpect(jsonPath("$.impact.kept").value(2));
        flushAndClear();

        Flight freeAfter = flightRepository.findById(free.getId()).orElseThrow();
        assertEquals(LocalTime.of(14, 45), freeAfter.getDepartureTime().toLocalTime(), "updated in place: same flight id");
        assertEquals(LocalTime.of(14, 45), freeAfter.getSegments().getFirst().getDepartureTime().toLocalTime());
        assertEquals(freeAfter.getDepartureTime(), freeAfter.getDepartureTimeUtc(), "UTC airports: UTC = local");
        assertEquals(0, freePrice.compareTo(baseFare(freeAfter).getPrice()), "only the time changed: the price stays");
        assertEquals(LocalTime.of(9, 0), flightRepository.findById(booked.getId()).orElseThrow().getDepartureTime().toLocalTime());
        assertEquals(LocalTime.of(9, 0), flightRepository.findById(detached.getId()).orElseThrow().getDepartureTime().toLocalTime());
        assertEquals(total, flightRepository.countBySchedule_Id(id), "no flight deleted or duplicated");
    }

    @Test
    void aPriceChangeRepricesOnlyFlightsWithoutBookings() throws Exception {
        Ctx c = ctx();
        Map<String, Object> body = request(c, r -> { });
        JsonNode created = create(c, body);
        long id = created.at("/schedule/schedule/id").asLong();
        List<Flight> flights = flights(id);
        Flight booked = flights.getFirst(), free = flights.getLast();
        BigDecimal bookedPrice = baseFare(booked).getPrice();
        book(booked);
        flushAndClear();
        body.put("version", created.at("/schedule/schedule/version").asLong());
        body.put("baseFarePrice", 300); body.put("priceVariationPercent", 0); body.put("refundAllowed", true);
        update(c, id, body).andExpect(status().isOk()).andExpect(jsonPath("$.impact.updated").value(flights.size() - 1));
        flushAndClear();
        FlightFare freeFare = baseFare(flightRepository.findById(free.getId()).orElseThrow());
        assertEquals(0, new BigDecimal("300.00").compareTo(freeFare.getPrice()), "variation 0: exactly the base price");
        assertTrue(freeFare.getRefundAllowed());
        assertEquals(0, bookedPrice.compareTo(baseFare(flightRepository.findById(booked.getId()).orElseThrow()).getPrice()));
    }

    @Test
    void aRecurrenceChangeDeletesRemovedDatesAndGeneratesNewOnes() throws Exception {
        Ctx c = ctx();
        Map<String, Object> body = request(c, r -> { });
        JsonNode created = create(c, body);
        long id = created.at("/schedule/schedule/id").asLong();
        List<Flight> flights = flights(id);
        List<Flight> thursdays = flights.stream().filter(f -> f.getScheduleDate().getDayOfWeek() == DayOfWeek.THURSDAY).toList();
        List<Flight> mondays = flights.stream().filter(f -> f.getScheduleDate().getDayOfWeek() == DayOfWeek.MONDAY).toList();
        Flight bookedThursday = thursdays.getFirst(), expiredThursday = thursdays.get(1);
        book(bookedThursday);
        Booking expired = book(expiredThursday);
        expired.setStatus(BookingStatus.EXPIRED);
        bookingRepository.save(expired);
        flushAndClear();

        body.put("version", created.at("/schedule/schedule/version").asLong());
        body.put("operatingDays", List.of("MONDAY", "FRIDAY"));
        LocalDate start = LocalDate.parse((String) body.get("effectiveStartDate")), end = LocalDate.parse((String) body.get("effectiveEndDate"));
        long fridays = start.datesUntil(end.plusDays(1)).filter(d -> d.getDayOfWeek() == DayOfWeek.FRIDAY).count();
        preview(c, Map.of("scheduleId", id, "action", "SAVE", "schedule", body))
                .andExpect(jsonPath("$.removed").value(thursdays.size() - 1)).andExpect(jsonPath("$.kept").value(1))
                .andExpect(jsonPath("$.unchanged").value(mondays.size())).andExpect(jsonPath("$.created").value((int) fridays))
                .andExpect(jsonPath("$.updated").value(0));
        update(c, id, body).andExpect(status().isOk())
                .andExpect(jsonPath("$.impact.removed").value(thursdays.size() - 1)).andExpect(jsonPath("$.impact.created").value((int) fridays));
        flushAndClear();

        List<Flight> after = flights(id);
        assertEquals(mondays.size() + fridays + 2, after.size(), "Mondays + Fridays + the booked Thursday + the cancelled one");
        assertTrue(after.stream().anyMatch(f -> f.getId().equals(bookedThursday.getId()) && f.getStatus() == FlightStatus.SCHEDULED));
        assertEquals(FlightStatus.CANCELLED, flightRepository.findById(expiredThursday.getId()).orElseThrow().getStatus(),
                "a flight referenced by an expired hold is cancelled, not deleted");
        assertTrue(mondays.stream().allMatch(m -> after.stream().anyMatch(f -> f.getId().equals(m.getId()))), "Mondays untouched (same ids)");
        assertEquals(after.size(), after.stream().map(Flight::getScheduleDate).distinct().count(), "one flight per date");
    }

    @Test
    void deactivationRemovesFreeFutureFlightsAndActivationRegeneratesThem() throws Exception {
        Ctx c = ctx();
        long id = create(c, request(c, r -> { })).at("/schedule/schedule/id").asLong();
        List<Flight> flights = flights(id);
        Flight booked = flights.get(2);
        book(booked);
        flushAndClear();

        preview(c, Map.of("scheduleId", id, "action", "DEACTIVATE"))
                .andExpect(jsonPath("$.removed").value(flights.size() - 1)).andExpect(jsonPath("$.kept").value(1));
        mvc.perform(post(BASE + "/" + id + "/deactivate").header("Authorization", c.token)).andExpect(status().isOk())
                .andExpect(jsonPath("$.schedule.schedule.active").value(false))
                .andExpect(jsonPath("$.impact.removed").value(flights.size() - 1)).andExpect(jsonPath("$.impact.kept").value(1));
        flushAndClear();
        assertEquals(1, flightRepository.countBySchedule_Id(id));
        assertTrue(flightRepository.findById(booked.getId()).isPresent(), "the booked flight keeps flying");
        mvc.perform(post(BASE + "/" + id + "/deactivate").header("Authorization", c.token)).andExpect(status().isUnprocessableEntity());

        preview(c, Map.of("scheduleId", id, "action", "ACTIVATE")).andExpect(jsonPath("$.created").value(flights.size() - 1));
        mvc.perform(post(BASE + "/" + id + "/activate").header("Authorization", c.token)).andExpect(status().isOk())
                .andExpect(jsonPath("$.impact.created").value(flights.size() - 1));
        flushAndClear();
        assertEquals(flights.size(), flightRepository.countBySchedule_Id(id));
    }

    @Test
    void editingAGeneratedFlightByHandDetachesIt() throws Exception {
        Ctx c = ctx();
        long id = create(c, request(c, r -> { })).at("/schedule/schedule/id").asLong();
        Flight flight = flights(id).getFirst();
        FlightSegment leg = flight.getSegments().getFirst();
        Map<String, Object> segment = new LinkedHashMap<>();
        segment.put("aircraftId", c.aircraft.getId()); segment.put("originAirportId", c.origin.getId()); segment.put("destinationAirportId", c.destination.getId());
        segment.put("flightNumber", leg.getFlightNumber());
        segment.put("departureTime", leg.getDepartureTime().plusHours(1).toString()); segment.put("arrivalTime", leg.getArrivalTime().plusHours(1).toString());
        flushAndClear();
        mvc.perform(put("/api/v1/airline-admin/flights/" + flight.getId()).header("Authorization", c.token).contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("segments", List.of(segment), "basePrice", 100, "currency", "EUR"))))
                .andExpect(status().isOk());
        flushAndClear();
        assertTrue(flightRepository.findById(flight.getId()).orElseThrow().isScheduleDetached());
    }

    // ---------- daylight saving time
    @Test
    void localDepartureTimesStayFixedAcrossBothDaylightSavingSwitches() throws Exception {
        Ctx c = ctx("Europe/Bucharest", "Europe/London");
        for (Month month : List.of(Month.MARCH, Month.OCTOBER)) {
            LocalDate switchDay = nextLastSunday(month);
            assertTrue(!switchDay.isAfter(today().plusDays(360)), "the switch day must be inside the one-year horizon");
            long id = create(c, request(c, r -> {
                r.put("recurrenceType", "DAILY"); r.remove("operatingDays");
                r.put("effectiveStartDate", switchDay.minusDays(1).toString()); r.put("effectiveEndDate", switchDay.plusDays(1).toString());
                r.put("departureTime", "10:00"); r.put("firstLegDurationMinutes", 180);
            })).at("/schedule/schedule/id").asLong();
            List<Flight> flights = flights(id);
            assertEquals(3, flights.size());
            for (Flight flight : flights) {
                FlightSegment leg = flight.getSegments().getFirst();
                ZonedDateTime local = leg.getDepartureTime().atZone(ZoneId.of("Europe/Bucharest"));
                assertEquals(LocalTime.of(10, 0), leg.getDepartureTime().toLocalTime(), "local departure stays 10:00 on " + flight.getScheduleDate());
                assertEquals(local.toInstant(), leg.getDepartureTimeUtc().toInstant(ZoneOffset.UTC), "UTC follows the offset of " + flight.getScheduleDate());
                assertEquals(Duration.ofMinutes(180), Duration.between(leg.getDepartureTimeUtc(), leg.getArrivalTimeUtc()));
                assertEquals(leg.getArrivalTimeUtc().atOffset(ZoneOffset.UTC).atZoneSameInstant(ZoneId.of("Europe/London")).toLocalDateTime(), leg.getArrivalTime());
            }
            // The UTC departure moves by one hour across the switch while the local time does not.
            Duration shift = Duration.between(flights.getFirst().getDepartureTimeUtc().toLocalTime(), flights.getLast().getDepartureTimeUtc().toLocalTime());
            assertEquals(month == Month.MARCH ? Duration.ofHours(-1) : Duration.ofHours(1), shift);
        }
    }

    // ---------- fixtures
    private record Ctx(Airline airline, Aircraft aircraft, Airport origin, Airport destination, String token, String adminName) { }

    private Ctx ctx() throws Exception { return ctx("UTC", "UTC"); }

    private Ctx ctx(String originZone, String destinationZone) throws Exception {
        String sfx = UUID.randomUUID().toString().replace("-", "").substring(0, 7).toUpperCase();
        Airline airline = new Airline(); airline.setName("Schedules " + sfx); airline.setCode("S" + sfx); airline.setCountry("Romania");
        airline = airlineRepository.save(airline);
        User admin = user(UserRole.AIRLINE_ADMIN, airline);
        return new Ctx(airline, aircraft(airline, 4), airport(originZone), airport(destinationZone), login(admin),
                admin.getFirstName() + " " + admin.getLastName());
    }

    /** Weekly on Monday and Thursday at 09:00 for six weeks from tomorrow. */
    private Map<String, Object> request(Ctx c, Consumer<Map<String, Object>> changes) {
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("aircraftId", c.aircraft.getId()); r.put("originAirportId", c.origin.getId()); r.put("destinationAirportId", c.destination.getId());
        r.put("flightNumber", "SC" + (100 + CODES.incrementAndGet() % 9000));
        r.put("departureTime", "09:00"); r.put("firstLegDurationMinutes", 120);
        r.put("recurrenceType", "WEEKLY"); r.put("operatingDays", List.of("MONDAY", "THURSDAY"));
        r.put("effectiveStartDate", today().plusDays(1).toString()); r.put("effectiveEndDate", today().plusDays(42).toString());
        r.put("baseFarePrice", 120); r.put("currency", "EUR"); r.put("priceVariationPercent", 20); r.put("refundAllowed", false);
        changes.accept(r);
        return r;
    }

    private JsonNode create(Ctx c, Map<String, Object> body) throws Exception {
        String response = mvc.perform(post(BASE).header("Authorization", c.token).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body)))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        flushAndClear();
        return read(response);
    }

    private ResultActions update(Ctx c, long id, Map<String, Object> body) throws Exception {
        return mvc.perform(put(BASE + "/" + id).header("Authorization", c.token).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body)));
    }

    private ResultActions preview(Ctx c, Map<String, Object> body) throws Exception {
        return mvc.perform(post(BASE + "/preview").header("Authorization", c.token).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body)))
                .andExpect(status().isOk());
    }

    private List<Flight> flights(long scheduleId) {
        return flightRepository.findBySchedule_IdInAndScheduleDateBetween(List.of(scheduleId), LocalDate.of(2000, 1, 1), LocalDate.of(9999, 1, 1))
                .stream().sorted(Comparator.comparing(Flight::getScheduleDate)).toList();
    }

    private static FlightFare baseFare(Flight flight) {
        return flight.getFares().stream().filter(FlightFare::isBaseTicket).findFirst().orElseThrow();
    }

    private void editPriceByHand(Flight flight, BigDecimal price) {
        FlightFare fare = baseFare(flight);
        FlightFare changes = new FlightFare(); changes.setFareName("Base ticket"); changes.setPrice(price); changes.setCurrency("EUR");
        changes.setPersonalItemIncluded(true); changes.setCabinBagIncluded(false); changes.setCheckedBagsIncluded(0);
        changes.setChangesAllowed(false); changes.setRefundAllowed(false);
        fareService.update(fare.getId(), changes);
    }

    private Booking book(Flight flight) {
        Flight loaded = flightRepository.findById(flight.getId()).orElseThrow();
        FlightFare fare = baseFare(loaded);
        Long seatId = aircraftSeatRepository.findByAircraft_Id(loaded.getAircraft().getId()).getFirst().getId();
        return bookingService.createBooking(user(UserRole.CUSTOMER, null).getId(), new BookingDtos.CreateRequest(
                List.of(new PassengerDtos.Request("Sched", "Check", LocalDate.now().minusYears(30), null, "RO", "+40712345678")),
                List.of(new BookingDtos.ItinerarySelection(loaded.getId(), fare.getId(),
                        List.of(new BookingDtos.SegmentSelection(loaded.getSegments().getFirst().getId(), List.of(new BookingDtos.SeatSelection(0, seatId)))), List.of()))));
    }

    private void flushAndClear() { entityManager.flush(); entityManager.clear(); }

    private static LocalDate today() { return LocalDate.now(ZoneOffset.UTC); }

    private static LocalDate firstOperatingDate(LocalDate from) {
        LocalDate d = from;
        while (d.getDayOfWeek() != DayOfWeek.MONDAY && d.getDayOfWeek() != DayOfWeek.THURSDAY) d = d.plusDays(1);
        return d;
    }

    private static LocalDate nextLastSunday(Month month) {
        LocalDate today = LocalDate.now(ZoneOffset.UTC).plusDays(2);
        LocalDate candidate = LocalDate.of(today.getYear(), month, 1).with(TemporalAdjusters.lastInMonth(DayOfWeek.SUNDAY));
        return candidate.isAfter(today) ? candidate : LocalDate.of(today.getYear() + 1, month, 1).with(TemporalAdjusters.lastInMonth(DayOfWeek.SUNDAY));
    }

    private Aircraft aircraft(Airline airline, int seats) {
        Aircraft aircraft = new Aircraft(); aircraft.setAirline(airline); aircraft.setModel("Schedule aircraft");
        aircraft.setRegistrationNumber("S" + UUID.randomUUID().toString().replace("-", "").substring(0, 9).toUpperCase()); aircraft.setTotalSeats(4);
        aircraft = aircraftRepository.save(aircraft);
        for (int i = 1; i <= seats; i++) { AircraftSeat seat = new AircraftSeat(); seat.setAircraft(aircraft); seat.setSeatNumber("A" + i); seat.setCabinClass(CabinClass.ECONOMY); aircraftSeatRepository.save(seat); }
        return aircraft;
    }

    private Airport airport(String zone) {
        StringBuilder code;
        do {
            int value = CODES.getAndIncrement();
            code = new StringBuilder(3);
            for (int i = 0; i < 3; i++) { code.append((char) ('A' + value % 26)); value /= 26; }
        } while (airportRepository.existsByIataCodeIgnoreCase(code.toString()));
        Airport a = new Airport(); a.setName("Schedules " + code); a.setIataCode(code.toString()); a.setCity("City " + code); a.setCountry("Romania"); a.setTimezone(zone);
        return airportRepository.save(a);
    }

    private User user(UserRole role, Airline airline) {
        User u = new User(); u.setFirstName("Sched"); u.setLastName("Admin" + CODES.incrementAndGet()); u.setEmail("sc-" + UUID.randomUUID() + "@example.com"); u.setPassword(PASSWORD);
        u.setRole(role); u.setAirline(airline); return userService.create(u);
    }

    private String login(User user) throws Exception {
        String body = mvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("email", user.getEmail(), "password", PASSWORD))))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return "Bearer " + read(body).get("accessToken").asText();
    }

    private JsonNode read(String body) {
        try { return json.readTree(body); } catch (Exception e) { throw new IllegalStateException(e); }
    }
}
