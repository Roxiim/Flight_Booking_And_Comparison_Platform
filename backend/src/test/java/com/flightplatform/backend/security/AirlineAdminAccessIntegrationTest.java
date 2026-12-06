package com.flightplatform.backend.security;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.flightplatform.backend.entity.*;
import com.flightplatform.backend.repository.*;
import com.flightplatform.backend.service.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Audit 03 (airline admin), group 2: M-1 (D15), A-11, A-12, A-13 (DA-7), A-18 (DA-6). */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class AirlineAdminAccessIntegrationTest {
    private static final String PASSWORD = "ValidPassword123!";
    private static final AtomicInteger CODES = new AtomicInteger(29_000);

    @Autowired MockMvc mvc;
    @Autowired UserService userService;
    @Autowired AirlineRepository airlineRepository;
    @Autowired AircraftRepository aircraftRepository;
    @Autowired AircraftSeatRepository aircraftSeatRepository;
    @Autowired AirportRepository airportRepository;
    @Autowired FlightRepository flightRepository;
    @Autowired FlightFareRepository fareRepository;
    @Autowired FlightFareService fareService;
    @Autowired ServiceRepository serviceRepository;
    @Autowired FlightServiceRepository flightServiceRepository;
    @Autowired com.flightplatform.backend.service.FlightService flightService;
    private final ObjectMapper json = new ObjectMapper();

    // ---------- M-1 (D15): the fleet is visible to admins only; per-flight seat maps stay public
    @Test
    void theFleetIsOnlyVisibleToAdmins() throws Exception {
        Ctx a = ctx(), b = ctx();
        Flight flight = flight(a, a.aircraft);
        String customer = login(user(UserRole.CUSTOMER, null));
        for (String path : List.of("/api/v1/aircraft", "/api/v1/aircraft/" + a.aircraft.getId(), "/api/v1/aircraft/" + a.aircraft.getId() + "/seats",
                "/api/v1/aircraft/by-airline/" + a.airline.getId())) {
            mvc.perform(get(path)).andExpect(status().isUnauthorized());
            mvc.perform(get(path).header("Authorization", customer)).andExpect(status().isForbidden());
        }
        mvc.perform(get("/api/v1/aircraft").header("Authorization", a.token)).andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.airlineId != " + a.airline.getId() + ")]").isEmpty());
        mvc.perform(get("/api/v1/aircraft/{id}/seats", b.aircraft.getId()).header("Authorization", a.token)).andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/aircraft").header("Authorization", login(user(UserRole.PLATFORM_ADMIN, null)))).andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.id == " + b.aircraft.getId() + ")]").isNotEmpty());
        mvc.perform(get("/api/v1/flights/{id}/segments/{sid}/seats", flight.getId(), flight.getSegments().getFirst().getId()))
                .andExpect(status().isOk());
    }

    // ---------- A-11: the CSV export answers 404/403, never 500
    @Test
    void manifestExportOfAForeignOrMissingFlightIsNotAServerError() throws Exception {
        Ctx a = ctx(), b = ctx();
        Flight foreign = flight(b, b.aircraft);
        for (String accept : List.of("text/csv", "application/json", "*/*")) {
            mvc.perform(get("/api/v1/airline-admin/manifest/export").param("flightId", foreign.getId().toString())
                    .header("Authorization", a.token).header("Accept", accept)).andExpect(status().isForbidden());
            mvc.perform(get("/api/v1/airline-admin/manifest/export").param("flightId", "99999999")
                    .header("Authorization", a.token).header("Accept", accept)).andExpect(status().isNotFound());
        }
    }

    // ---------- A-12: a fare is public, like /flights/{id}/fares
    @Test
    void aFareCanBeReadWithoutSigningIn() throws Exception {
        Ctx a = ctx();
        FlightFare fare = fare(flight(a, a.aircraft));
        mvc.perform(get("/api/v1/flight-fares/{id}", fare.getId())).andExpect(status().isOk()).andExpect(jsonPath("$.price").value(100.0));
    }

    // ---------- A-13 (DA-7): airline admins write only through /airline-admin/**
    @Test
    void airlineAdminsCannotUseTheGenericWriteEndpoints() throws Exception {
        Ctx a = ctx();
        Flight flight = flight(a, a.aircraft);
        FlightFare fare = fare(flight);
        Aircraft spare = aircraft(a.airline, 0);
        Long seatId = aircraftSeatRepository.findByAircraft_Id(a.aircraft.getId()).getFirst().getId();
        Long serviceId = globalService().getId();
        String fareJson = json.writeValueAsString(Map.of("fareName", "Base ticket", "price", 120, "currency", "EUR", "personalItemIncluded", true,
                "cabinBagIncluded", false, "checkedBagsIncluded", 0, "changesAllowed", false, "refundAllowed", true));
        String aircraftJson = json.writeValueAsString(Map.of("airlineId", a.airline.getId(), "model", "Generic", "registrationNumber", "G" + CODES.incrementAndGet(), "totalSeats", 4));
        String seatJson = json.writeValueAsString(Map.of("seatNumber", "9A", "cabinClass", "ECONOMY", "additionalPrice", 0, "rowNumber", 9, "seatColumn", "A"));
        List<MockHttpServletRequestBuilder> calls = List.of(
                post("/api/v1/flights").contentType(MediaType.APPLICATION_JSON).content(genericFlight(a, 96)),
                put("/api/v1/flights/" + flight.getId()).contentType(MediaType.APPLICATION_JSON).content(genericFlight(a, 72)),
                delete("/api/v1/flights/" + flight.getId()),
                post("/api/v1/flights/" + flight.getId() + "/fares").contentType(MediaType.APPLICATION_JSON).content(fareJson),
                put("/api/v1/flight-fares/" + fare.getId()).contentType(MediaType.APPLICATION_JSON).content(fareJson),
                delete("/api/v1/flight-fares/" + fare.getId()),
                post("/api/v1/aircraft").contentType(MediaType.APPLICATION_JSON).content(aircraftJson),
                put("/api/v1/aircraft/" + spare.getId()).contentType(MediaType.APPLICATION_JSON).content(aircraftJson),
                delete("/api/v1/aircraft/" + spare.getId()),
                post("/api/v1/aircraft/" + a.aircraft.getId() + "/seats").contentType(MediaType.APPLICATION_JSON).content(seatJson),
                delete("/api/v1/aircraft-seats/" + seatId),
                put("/api/v1/flights/" + flight.getId() + "/services/" + serviceId),
                delete("/api/v1/flights/" + flight.getId() + "/services/" + serviceId));
        for (MockHttpServletRequestBuilder call : calls) mvc.perform(call.header("Authorization", a.token)).andExpect(status().isForbidden());

        // The platform admin keeps the generic API.
        mvc.perform(put("/api/v1/flight-fares/{id}", fare.getId()).header("Authorization", login(user(UserRole.PLATFORM_ADMIN, null)))
                .contentType(MediaType.APPLICATION_JSON).content(fareJson)).andExpect(status().isOk());
    }

    @Test
    void theAirlineAdminApiCoversFaresStatusServicesAndAircraftRemoval() throws Exception {
        Ctx a = ctx(), b = ctx();
        Flight flight = flight(a, a.aircraft);
        fare(flight);
        String fareJson = json.writeValueAsString(Map.of("price", 135.5, "changesAllowed", true, "refundAllowed", true));
        mvc.perform(put("/api/v1/airline-admin/flights/{id}/fare", flight.getId()).header("Authorization", a.token)
                        .contentType(MediaType.APPLICATION_JSON).content(fareJson))
                .andExpect(status().isOk()).andExpect(jsonPath("$.price").value(135.5)).andExpect(jsonPath("$.refundAllowed").value(true))
                .andExpect(jsonPath("$.currency").value("EUR"));
        Flight noFare = flight(a, a.aircraft);
        mvc.perform(put("/api/v1/airline-admin/flights/{id}/fare", noFare.getId()).header("Authorization", a.token)
                .contentType(MediaType.APPLICATION_JSON).content(fareJson)).andExpect(status().isOk());
        assertEquals(1, fareRepository.findByFlight_Id(noFare.getId()).size());
        mvc.perform(put("/api/v1/airline-admin/flights/{id}/fare", flight(b, b.aircraft).getId()).header("Authorization", a.token)
                .contentType(MediaType.APPLICATION_JSON).content(fareJson)).andExpect(status().isForbidden());

        // DA-11: DELAYED <-> SCHEDULED through the status action; cancelling has its own action.
        mvc.perform(post("/api/v1/airline-admin/flights/{id}/status", flight.getId()).header("Authorization", a.token)
                .contentType(MediaType.APPLICATION_JSON).content("{\"status\":\"DELAYED\"}")).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("DELAYED"));
        mvc.perform(post("/api/v1/airline-admin/flights/{id}/status", flight.getId()).header("Authorization", a.token)
                .contentType(MediaType.APPLICATION_JSON).content("{\"status\":\"SCHEDULED\"}")).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("SCHEDULED"));
        mvc.perform(post("/api/v1/airline-admin/flights/{id}/status", flight.getId()).header("Authorization", a.token)
                .contentType(MediaType.APPLICATION_JSON).content("{\"status\":\"CANCELLED\"}")).andExpect(status().isUnprocessableEntity());

        Long serviceId = globalService().getId();
        mvc.perform(put("/api/v1/airline-admin/flights/{id}/services/{sid}", flight.getId(), serviceId).header("Authorization", a.token))
                .andExpect(status().isOk());
        mvc.perform(delete("/api/v1/airline-admin/flights/{id}/services/{sid}", flight.getId(), serviceId).header("Authorization", a.token))
                .andExpect(status().isNoContent());

        Aircraft spare = aircraft(a.airline, 0);
        mvc.perform(delete("/api/v1/airline-admin/aircraft/{id}", b.aircraft.getId()).header("Authorization", a.token)).andExpect(status().isForbidden());
        mvc.perform(delete("/api/v1/airline-admin/aircraft/{id}", spare.getId()).header("Authorization", a.token)).andExpect(status().isNoContent());
        assertFalse(aircraftRepository.existsById(spare.getId()));
    }

    // ---------- A-18 (DA-6): the owner manages a mixed itinerary; the leg operator reads it
    @Test
    void theOwnerCanRepriceAMixedItineraryButNotChangeTheForeignLeg() throws Exception {
        Ctx owner = ctx(), operator = ctx();
        Flight mixed = mixedFlight(owner, operator);
        fare(mixed);
        mvc.perform(put("/api/v1/airline-admin/flights/{id}", mixed.getId()).header("Authorization", owner.token)
                .contentType(MediaType.APPLICATION_JSON).content(adminBody(mixed, 0, "180.00"))).andExpect(status().isOk());
        Flight reloaded = flightRepository.findById(mixed.getId()).orElseThrow();
        assertEquals(operator.airline.getId(), reloaded.getSegments().get(1).getAirline().getId());
        assertEquals(0, new BigDecimal("180.00").compareTo(fareRepository.findByFlight_Id(mixed.getId()).getFirst().getPrice()));

        mvc.perform(put("/api/v1/airline-admin/flights/{id}", mixed.getId()).header("Authorization", owner.token)
                .contentType(MediaType.APPLICATION_JSON).content(adminBody(mixed, 30, "180.00"))).andExpect(status().isUnprocessableEntity());
    }

    @Test
    void theLegOperatorCanReadButNotChangeAMixedItinerary() throws Exception {
        Ctx owner = ctx(), operator = ctx(), outsider = ctx();
        Flight mixed = mixedFlight(owner, operator);
        fare(mixed);
        Long foreignLeg = mixed.getSegments().get(1).getId(), ownerLeg = mixed.getSegments().get(0).getId();
        mvc.perform(get("/api/v1/airline-admin/flights/{id}", mixed.getId()).header("Authorization", operator.token)).andExpect(status().isOk());
        mvc.perform(get("/api/v1/airline-admin/manifest").param("flightId", mixed.getId().toString()).header("Authorization", operator.token)).andExpect(status().isOk());
        mvc.perform(get("/api/v1/airline-admin/flights/{id}/segments/{sid}/seats", mixed.getId(), foreignLeg).header("Authorization", operator.token)).andExpect(status().isOk());
        mvc.perform(get("/api/v1/airline-admin/flights/{id}/segments/{sid}/seats", mixed.getId(), ownerLeg).header("Authorization", operator.token)).andExpect(status().isForbidden());
        mvc.perform(put("/api/v1/airline-admin/flights/{id}", mixed.getId()).header("Authorization", operator.token)
                .contentType(MediaType.APPLICATION_JSON).content(adminBody(mixed, 0, "1.00"))).andExpect(status().isForbidden());
        mvc.perform(post("/api/v1/airline-admin/flights/{id}/cancel", mixed.getId()).header("Authorization", operator.token)).andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/airline-admin/flights/{id}", mixed.getId()).header("Authorization", outsider.token)).andExpect(status().isForbidden());
        assertEquals(FlightStatus.SCHEDULED, flightRepository.findById(mixed.getId()).orElseThrow().getStatus());
    }

    // ---------- fixtures
    private record Ctx(Airline airline, Aircraft aircraft, String token) { }

    private Ctx ctx() throws Exception {
        String sfx = UUID.randomUUID().toString().replace("-", "").substring(0, 7).toUpperCase();
        Airline airline = new Airline(); airline.setName("Access " + sfx); airline.setCode("X" + sfx); airline.setCountry("Romania");
        airline = airlineRepository.save(airline);
        return new Ctx(airline, aircraft(airline, 4), login(user(UserRole.AIRLINE_ADMIN, airline)));
    }

    private Aircraft aircraft(Airline airline, int seats) {
        Aircraft aircraft = new Aircraft(); aircraft.setAirline(airline); aircraft.setModel("Access aircraft");
        aircraft.setRegistrationNumber("X" + UUID.randomUUID().toString().replace("-", "").substring(0, 9).toUpperCase()); aircraft.setTotalSeats(Math.max(seats, 4));
        aircraft = aircraftRepository.save(aircraft);
        for (int i = 1; i <= seats; i++) { AircraftSeat seat = new AircraftSeat(); seat.setAircraft(aircraft); seat.setSeatNumber("A" + i); seat.setCabinClass(CabinClass.ECONOMY); aircraftSeatRepository.save(seat); }
        return aircraft;
    }

    private FlightSegment segment(int sequence, Airline airline, Aircraft aircraft, Airport from, Airport to, LocalDateTime dep, LocalDateTime arr) {
        FlightSegment s = new FlightSegment(); s.setSequenceNumber(sequence); s.setAirline(airline); s.setAircraft(aircraft);
        s.setOriginAirport(from); s.setDestinationAirport(to); s.setFlightNumber("AC" + (100 + CODES.incrementAndGet() % 900));
        s.setDepartureTime(dep); s.setArrivalTime(arr); return s;
    }

    private Flight flight(Ctx c, Aircraft aircraft) {
        LocalDateTime dep = LocalDateTime.now(ZoneOffset.UTC).plusHours(72).withMinute(0).withSecond(0).withNano(0);
        Flight flight = new Flight(); flight.setStatus(FlightStatus.SCHEDULED);
        flight.setSegments(new ArrayList<>(List.of(segment(1, c.airline, aircraft, airport(), airport(), dep, dep.plusHours(2)))));
        return flightService.create(flight);
    }

    private Flight mixedFlight(Ctx owner, Ctx operator) {
        LocalDateTime dep = LocalDateTime.now(ZoneOffset.UTC).plusHours(72).withMinute(0).withSecond(0).withNano(0);
        Airport a = airport(), b = airport(), c = airport();
        Flight flight = new Flight(); flight.setStatus(FlightStatus.SCHEDULED);
        flight.setSegments(new ArrayList<>(List.of(segment(1, owner.airline, owner.aircraft, a, b, dep, dep.plusHours(2)),
                segment(2, operator.airline, operator.aircraft, b, c, dep.plusHours(3), dep.plusHours(5)))));
        return flightService.create(flight);
    }

    private FlightFare fare(Flight flight) {
        FlightFare fare = new FlightFare(); fare.setFareName("Basic"); fare.setPrice(new BigDecimal("100.00")); fare.setCurrency("EUR");
        fare.setPersonalItemIncluded(true); fare.setCabinBagIncluded(false); fare.setCheckedBagsIncluded(0); fare.setChangesAllowed(false); fare.setRefundAllowed(false);
        return fareService.create(flight.getId(), fare);
    }

    private com.flightplatform.backend.entity.Service globalService() {
        com.flightplatform.backend.entity.Service s = new com.flightplatform.backend.entity.Service();
        s.setName("Access service " + UUID.randomUUID()); s.setDescription("Info");
        return serviceRepository.save(s);
    }

    /** Body for PUT /airline-admin/flights/{id}: the current segments, the last one shifted by {@code shiftMinutes}. */
    private String adminBody(Flight flight, int shiftMinutes, String price) throws Exception {
        List<Map<String, Object>> segments = new ArrayList<>();
        List<FlightSegment> current = flightRepository.findById(flight.getId()).orElseThrow().getSegments();
        for (int i = 0; i < current.size(); i++) {
            FlightSegment s = current.get(i); int shift = i == current.size() - 1 ? shiftMinutes : 0;
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("aircraftId", s.getAircraft().getId()); m.put("originAirportId", s.getOriginAirport().getId()); m.put("destinationAirportId", s.getDestinationAirport().getId());
            m.put("flightNumber", s.getFlightNumber()); m.put("departureTime", s.getDepartureTime().plusMinutes(shift).toString()); m.put("arrivalTime", s.getArrivalTime().plusMinutes(shift).toString());
            segments.add(m);
        }
        return json.writeValueAsString(Map.of("segments", segments, "basePrice", new BigDecimal(price), "currency", "EUR"));
    }

    private String genericFlight(Ctx c, int hoursAhead) throws Exception {
        LocalDateTime dep = LocalDateTime.now(ZoneOffset.UTC).plusHours(hoursAhead).withMinute(0).withSecond(0).withNano(0);
        Airport from = airport(), to = airport();
        Map<String, Object> s = new LinkedHashMap<>();
        s.put("sequenceNumber", 1); s.put("airlineId", c.airline.getId()); s.put("aircraftId", c.aircraft.getId());
        s.put("originAirportId", from.getId()); s.put("destinationAirportId", to.getId());
        s.put("flightNumber", "GN101"); s.put("departureTime", dep.toString()); s.put("arrivalTime", dep.plusHours(2).toString());
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("airlineId", c.airline.getId()); body.put("aircraftId", c.aircraft.getId()); body.put("originAirportId", from.getId());
        body.put("destinationAirportId", to.getId()); body.put("flightNumber", "GN101"); body.put("departureTime", dep.toString());
        body.put("arrivalTime", dep.plusHours(2).toString()); body.put("numberOfStops", 0); body.put("status", "SCHEDULED"); body.put("segments", List.of(s));
        return json.writeValueAsString(body);
    }

    private Airport airport() {
        StringBuilder code;
        do {
            int value = CODES.getAndIncrement();
            code = new StringBuilder(3);
            for (int i = 0; i < 3; i++) { code.append((char) ('A' + value % 26)); value /= 26; }
        } while (airportRepository.existsByIataCodeIgnoreCase(code.toString()));
        Airport a = new Airport(); a.setName("Access " + code); a.setIataCode(code.toString()); a.setCity("City " + code); a.setCountry("Romania"); a.setTimezone("UTC");
        return airportRepository.save(a);
    }

    private User user(UserRole role, Airline airline) {
        User u = new User(); u.setFirstName("Account"); u.setLastName("Holder"); u.setEmail("ac-" + UUID.randomUUID() + "@example.com"); u.setPassword(PASSWORD);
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
