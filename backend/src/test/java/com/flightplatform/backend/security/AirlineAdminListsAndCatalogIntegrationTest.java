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

/** Audit 03 (airline admin), group 3: A-08, A-15, A-16 (DA-8), M-2. */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class AirlineAdminListsAndCatalogIntegrationTest {
    private static final String PASSWORD = "ValidPassword123!";
    private static final AtomicInteger CODES = new AtomicInteger(31_000);

    @Autowired MockMvc mvc;
    @Autowired UserService userService;
    @Autowired AirlineRepository airlineRepository;
    @Autowired AircraftRepository aircraftRepository;
    @Autowired AircraftSeatRepository aircraftSeatRepository;
    @Autowired AirportRepository airportRepository;
    @Autowired FlightRepository flightRepository;
    @Autowired FlightFareService fareService;
    @Autowired AddonRepository addonRepository;
    @Autowired FlightAddonPriceRepository addonPriceRepository;
    @Autowired ServiceRepository serviceRepository;
    @Autowired FlightServiceRepository flightServiceRepository;
    @Autowired BookingService bookingService;
    @Autowired com.flightplatform.backend.service.FlightService flightService;
    @Autowired jakarta.persistence.EntityManager entityManager;
    private final ObjectMapper json = new ObjectMapper();

    // ---------- A-08: server-side paging, upcoming by default, booked flights flagged
    @Test
    void theFlightListIsPagedAndShowsUpcomingFlightsByDefault() throws Exception {
        Ctx c = ctx();
        Flight first = flight(c, c.aircraft, 24), second = flight(c, c.aircraft, 48), third = flight(c, c.aircraft, 72);
        Flight past = flight(c, c.aircraft, 96);
        movePast(past);
        book(second);

        mvc.perform(get("/api/v1/airline-admin/flights").param("size", "2").header("Authorization", c.token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.flights.content.length()").value(2))
                .andExpect(jsonPath("$.flights.totalElements").value(3))
                .andExpect(jsonPath("$.flights.content[0].id").value(first.getId().intValue()))
                .andExpect(jsonPath("$.bookedFlightIds", hasItem(second.getId().intValue())));
        mvc.perform(get("/api/v1/airline-admin/flights").param("departure", "PAST").header("Authorization", c.token))
                .andExpect(status().isOk()).andExpect(jsonPath("$.flights.totalElements").value(1))
                .andExpect(jsonPath("$.flights.content[0].id").value(past.getId().intValue()));
        mvc.perform(get("/api/v1/airline-admin/flights").param("departure", "ALL").header("Authorization", c.token))
                .andExpect(status().isOk()).andExpect(jsonPath("$.flights.totalElements").value(4));
        mvc.perform(get("/api/v1/airline-admin/flights").param("search", third.getFlightNumber().toLowerCase()).header("Authorization", c.token))
                .andExpect(status().isOk()).andExpect(jsonPath("$.flights.content[*].id", hasItem(third.getId().intValue())));
        mvc.perform(get("/api/v1/airline-admin/flights").param("sortBy", "hack").header("Authorization", c.token)).andExpect(status().isUnprocessableEntity());
        mvc.perform(get("/api/v1/airline-admin/flights").param("size", "1000").header("Authorization", c.token)).andExpect(status().isUnprocessableEntity());
        mvc.perform(get("/api/v1/airline-admin/flights").param("departure", "SOON").header("Authorization", c.token)).andExpect(status().isUnprocessableEntity());
    }

    @Test
    void lightweightFlightOptionsListSegmentsWithoutFullDetails() throws Exception {
        Ctx c = ctx(), other = ctx();
        Flight own = flight(c, c.aircraft, 24);
        flight(other, other.aircraft, 24);
        mvc.perform(get("/api/v1/airline-admin/flights/options").header("Authorization", c.token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].id").value(own.getId().intValue()))
                .andExpect(jsonPath("$[0].owned").value(true))
                .andExpect(jsonPath("$[0].segments[0].id").value(own.getSegments().getFirst().getId().intValue()))
                .andExpect(jsonPath("$[0].fares").doesNotExist());
    }

    @Test
    void aircraftListCountsFlightsWithoutLoadingTheInventory() throws Exception {
        Ctx c = ctx();
        flight(c, c.aircraft, 24); flight(c, c.aircraft, 48);
        mvc.perform(get("/api/v1/airline-admin/aircraft").header("Authorization", c.token))
                .andExpect(status().isOk()).andExpect(jsonPath("$.aircraft[0].associatedFlights").value(2));
        mvc.perform(get("/api/v1/airline-admin/aircraft/{id}", c.aircraft.getId()).header("Authorization", c.token))
                .andExpect(status().isOk()).andExpect(jsonPath("$.associatedFlights").value(2));
    }

    @Test
    void addonPricesAreReadPerFlightAndSummarisedByCounts() throws Exception {
        Ctx c = ctx(), other = ctx();
        Flight one = flight(c, c.aircraft, 24), two = flight(c, c.aircraft, 48), foreign = flight(other, other.aircraft, 24);
        fare(one); fare(two);
        Addon bag = addon(AddonType.BAGGAGE), meal = addon(AddonType.SERVICE);
        offer(one, bag); offer(one, meal); offer(two, meal);
        // Catalog add-ons committed by other test classes may also be provisioned with the fares: compare with the repository.
        List<FlightAddonPrice> offersOne = addonPriceRepository.findByFlight_Id(one.getId()), offersTwo = addonPriceRepository.findByFlight_Id(two.getId());
        long baggage = java.util.stream.Stream.concat(offersOne.stream(), offersTwo.stream()).filter(o -> o.getAddon().getAddonType() == AddonType.BAGGAGE).count();
        mvc.perform(get("/api/v1/airline-admin/flights/{id}/addon-prices", one.getId()).header("Authorization", c.token))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(offersOne.size()))
                .andExpect(jsonPath("$[*].addonId", hasItems(bag.getId().intValue(), meal.getId().intValue())));
        mvc.perform(get("/api/v1/airline-admin/flights/{id}/addon-prices", foreign.getId()).header("Authorization", c.token))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/airline-admin/pricing/summary").header("Authorization", c.token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.flights").value(2)).andExpect(jsonPath("$.flightsWithBaseFare").value(2))
                .andExpect(jsonPath("$.configuredFares").value(2)).andExpect(jsonPath("$.addonOffers").value(offersOne.size() + offersTwo.size()))
                .andExpect(jsonPath("$.baggageOffers").value((int) baggage));
    }

    // ---------- A-15: validations
    @Test
    void pricesSeatCapacityFlightNumbersAndDurationsAreValidated() throws Exception {
        Ctx c = ctx();
        mvc.perform(post("/api/v1/airline-admin/aircraft/{id}/seats", c.aircraft.getId()).header("Authorization", c.token).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("seatNumber", "7A", "cabinClass", "ECONOMY", "additionalPrice", 12.345, "rowNumber", 7, "seatColumn", "A"))))
                .andExpect(status().isBadRequest());
        mvc.perform(post("/api/v1/airline-admin/aircraft").header("Authorization", c.token).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("model", "Huge", "registrationNumber", "HG" + CODES.incrementAndGet(), "totalSeats", 100000))))
                .andExpect(status().isBadRequest());

        Airport a = airport(), b = airport();
        LocalDateTime day = LocalDateTime.now(ZoneOffset.UTC).plusDays(5).withHour(8).withMinute(0).withSecond(0).withNano(0);
        mvc.perform(createFlight(c, "<b>x</b>", a, b, day, day.plusHours(2))).andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.message", containsString("flight number")));
        mvc.perform(createFlight(c, "rx 450", a, b, day, day.plusHours(21))).andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.message", containsString("20 hours")));
        mvc.perform(createFlight(c, "rx450", a, b, day, day.plusHours(2))).andExpect(status().isCreated())
                .andExpect(jsonPath("$.flightNumber").value("RX450"));
        // The same number on the same local day for a different leg is refused; another day is fine.
        mvc.perform(createFlight(c, "RX450", a, b, day.plusHours(6), day.plusHours(8))).andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.message", containsString("already used")));
        mvc.perform(createFlight(c, "RX450", a, b, day.plusDays(1), day.plusDays(1).plusHours(2))).andExpect(status().isCreated());
    }

    // ---------- A-16 (DA-8): deletions with dependencies
    @Test
    void anUnusedAircraftIsDeletedWithItsSeatsButAUsedOneIsKept() throws Exception {
        Ctx c = ctx();
        Aircraft spare = aircraft(c.airline, 3);
        mvc.perform(delete("/api/v1/airline-admin/aircraft/{id}", spare.getId()).header("Authorization", c.token)).andExpect(status().isNoContent());
        assertFalse(aircraftRepository.existsById(spare.getId()));
        assertTrue(aircraftSeatRepository.findByAircraft_Id(spare.getId()).isEmpty());

        flight(c, c.aircraft, 24);
        mvc.perform(delete("/api/v1/airline-admin/aircraft/{id}", c.aircraft.getId()).header("Authorization", c.token)).andExpect(status().isUnprocessableEntity());
        assertEquals(4, aircraftSeatRepository.findByAircraft_Id(c.aircraft.getId()).size());
    }

    @Test
    void deletingAnOwnServiceDetachesItFromFlights() throws Exception {
        Ctx c = ctx();
        Flight flight = flight(c, c.aircraft, 24);
        Long serviceId = ownService(c);
        mvc.perform(put("/api/v1/airline-admin/flights/{id}/services/{sid}", flight.getId(), serviceId).header("Authorization", c.token)).andExpect(status().isOk());
        mvc.perform(delete("/api/v1/airline-admin/services/{id}", serviceId).header("Authorization", c.token)).andExpect(status().isNoContent());
        assertFalse(serviceRepository.existsById(serviceId));
        assertFalse(flightServiceRepository.existsByService_Id(serviceId));
    }

    // ---------- M-2: own services attached to every upcoming flight, or removed from all, in batches
    @Test
    void anOwnServiceCanBeAttachedToAllUpcomingFlightsAndRemovedFromAll() throws Exception {
        Ctx c = ctx(), other = ctx();
        Flight one = flight(c, c.aircraft, 24), two = flight(c, c.aircraft, 48), past = flight(c, c.aircraft, 72), cancelled = flight(c, c.aircraft, 96);
        movePast(past);
        flightService.cancel(cancelled.getId());
        Flight foreign = flight(other, other.aircraft, 24);
        Long serviceId = ownService(c);

        mvc.perform(post("/api/v1/airline-admin/services/{id}/flights/upcoming", serviceId).header("Authorization", c.token))
                .andExpect(status().isOk()).andExpect(jsonPath("$.affectedFlights").value(2));
        assertTrue(flightServiceRepository.existsByFlight_IdAndService_Id(one.getId(), serviceId));
        assertTrue(flightServiceRepository.existsByFlight_IdAndService_Id(two.getId(), serviceId));
        assertFalse(flightServiceRepository.existsByFlight_IdAndService_Id(past.getId(), serviceId));
        assertFalse(flightServiceRepository.existsByFlight_IdAndService_Id(cancelled.getId(), serviceId));
        assertFalse(flightServiceRepository.existsByFlight_IdAndService_Id(foreign.getId(), serviceId));
        // Repeating is harmless.
        mvc.perform(post("/api/v1/airline-admin/services/{id}/flights/upcoming", serviceId).header("Authorization", c.token))
                .andExpect(status().isOk()).andExpect(jsonPath("$.affectedFlights").value(0));
        mvc.perform(get("/api/v1/airline-admin/flights/{id}/services", one.getId()).header("Authorization", c.token))
                .andExpect(status().isOk()).andExpect(jsonPath("$[*].id", hasItem(serviceId.intValue())));

        mvc.perform(delete("/api/v1/airline-admin/services/{id}/flights", serviceId).header("Authorization", c.token))
                .andExpect(status().isOk()).andExpect(jsonPath("$.affectedFlights").value(2));
        assertFalse(flightServiceRepository.existsByService_Id(serviceId));

        Long foreignService = ownService(other);
        mvc.perform(post("/api/v1/airline-admin/services/{id}/flights/upcoming", foreignService).header("Authorization", c.token)).andExpect(status().isForbidden());
        mvc.perform(delete("/api/v1/airline-admin/services/{id}/flights", foreignService).header("Authorization", c.token)).andExpect(status().isForbidden());
    }

    // ---------- Audit 03, after group 3: the public list of a flight's services shows only the attached ones
    @Test
    void thePublicFlightServicesListShowsOnlyAttachedServices() throws Exception {
        Ctx c = ctx();
        Flight flight = flight(c, c.aircraft, 24);
        // Created after the flight, so it is not attached automatically.
        Service global = new Service(); global.setName("Unattached global " + UUID.randomUUID()); global = serviceRepository.save(global);
        Long own = ownService(c), unattachedOwn = ownService(c);
        mvc.perform(put("/api/v1/airline-admin/flights/{id}/services/{sid}", flight.getId(), own).header("Authorization", c.token)).andExpect(status().isOk());

        mvc.perform(get("/api/v1/flights/{id}/services", flight.getId()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[*].id", hasItem(own.intValue())))
                .andExpect(jsonPath("$[*].id", not(hasItem(global.getId().intValue()))))
                .andExpect(jsonPath("$[*].id", not(hasItem(unattachedOwn.intValue()))));
        // Without services named like a paid add-on, the public list matches the services attached in the flight details.
        entityManager.flush(); entityManager.clear(); // one shared test transaction: reload the flight as a new request would
        String details = mvc.perform(get("/api/v1/airline-admin/flights/{id}", flight.getId()).header("Authorization", c.token)).andReturn().getResponse().getContentAsString();
        String listed = mvc.perform(get("/api/v1/flights/{id}/services", flight.getId())).andReturn().getResponse().getContentAsString();
        Set<Long> fromDetails = new HashSet<>(), fromList = new HashSet<>();
        json.readTree(details).path("services").forEach(n -> fromDetails.add(n.get("id").asLong()));
        json.readTree(listed).forEach(n -> fromList.add(n.get("id").asLong()));
        assertEquals(fromDetails, fromList);
        mvc.perform(delete("/api/v1/airline-admin/flights/{id}/services/{sid}", flight.getId(), own).header("Authorization", c.token)).andExpect(status().isNoContent());
        mvc.perform(get("/api/v1/flights/{id}/services", flight.getId()))
                .andExpect(status().isOk()).andExpect(jsonPath("$[*].id", not(hasItem(own.intValue()))));
    }

    // ---------- After group 5: the search shows the customer only the services attached to the flight
    @Test
    void theSearchShowsOnlyServicesAttachedToTheFlightLikeTheServicesList() throws Exception {
        Ctx c = ctx();
        Flight flight = flight(c, c.aircraft, 30);
        fare(flight);
        Service unattachedGlobal = new Service(); unattachedGlobal.setName("Unattached global " + UUID.randomUUID()); unattachedGlobal = serviceRepository.save(unattachedGlobal);
        Service attachedGlobal = new Service(); attachedGlobal.setName("Attached global " + UUID.randomUUID()); attachedGlobal = serviceRepository.save(attachedGlobal);
        Long attachedOwn = ownService(c), unattachedOwn = ownService(c);
        mvc.perform(put("/api/v1/airline-admin/flights/{id}/services/{sid}", flight.getId(), attachedOwn).header("Authorization", c.token)).andExpect(status().isOk());
        mvc.perform(put("/api/v1/airline-admin/flights/{id}/services/{sid}", flight.getId(), attachedGlobal.getId()).header("Authorization", c.token)).andExpect(status().isOk());
        entityManager.flush(); entityManager.clear();

        FlightSegment leg = flightRepository.findById(flight.getId()).orElseThrow().getSegments().getFirst();
        String body = mvc.perform(get("/api/v1/flights/search").param("origin", leg.getOriginAirport().getIataCode())
                        .param("destination", leg.getDestinationAirport().getIataCode())
                        .param("departureDate", leg.getDepartureTime().toLocalDate().toString()).param("passengers", "1"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        JsonNode item = null;
        for (JsonNode n : json.readTree(body).path("outbound").path("content")) if (n.get("itineraryId").asLong() == flight.getId()) item = n;
        assertNotNull(item, "the flight is found by the search");
        Set<Long> searched = new HashSet<>(), fareServices = new HashSet<>(), listed = new HashSet<>();
        item.path("segments").get(0).path("services").forEach(n -> searched.add(n.get("id").asLong()));
        item.path("fares").get(0).path("includedServices").forEach(n -> fareServices.add(n.get("id").asLong()));
        json.readTree(mvc.perform(get("/api/v1/flights/{id}/services", flight.getId())).andReturn().getResponse().getContentAsString())
                .forEach(n -> listed.add(n.get("id").asLong()));

        assertTrue(searched.containsAll(Set.of(attachedOwn, attachedGlobal.getId())), "attached services are shown: " + searched);
        assertFalse(searched.contains(unattachedOwn), "an own service that is not attached is hidden");
        assertFalse(searched.contains(unattachedGlobal.getId()), "a shared service that is not attached is hidden");
        assertEquals(listed, searched, "search and GET /flights/{id}/services show the same services");
        assertEquals(searched, fareServices, "the fare lists the same services as the leg");

        mvc.perform(delete("/api/v1/airline-admin/flights/{id}/services/{sid}", flight.getId(), attachedOwn).header("Authorization", c.token)).andExpect(status().isNoContent());
        entityManager.flush(); entityManager.clear();
        mvc.perform(get("/api/v1/flights/search").param("origin", leg.getOriginAirport().getIataCode())
                        .param("destination", leg.getDestinationAirport().getIataCode())
                        .param("departureDate", leg.getDepartureTime().toLocalDate().toString()).param("passengers", "1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.outbound.content[0].segments[0].services[*].id", not(hasItem(attachedOwn.intValue()))))
                .andExpect(jsonPath("$.outbound.content[0].segments[0].services[*].id", hasItem(attachedGlobal.getId().intValue())));
    }

    // ---------- After group 5, option A: a descriptive service named like a paid add-on is hidden in every customer view
    @Test
    void aServiceNamedLikeAPaidAddonIsHiddenFromCustomersButKeptForTheAirlineAdmin() throws Exception {
        Ctx c = ctx();
        Flight flight = flight(c, c.aircraft, 30);
        fare(flight);
        Addon paid = addon(AddonType.SERVICE); // e.g. "In-flight meal" sold with a price
        Service sameName = new Service(); sameName.setName("  " + paid.getName().toUpperCase() + " "); sameName.setDescription("Duplicate of a paid product");
        sameName = serviceRepository.save(sameName);
        Long free = ownService(c);
        for (Long id : List.of(sameName.getId(), free))
            mvc.perform(put("/api/v1/airline-admin/flights/{id}/services/{sid}", flight.getId(), id).header("Authorization", c.token)).andExpect(status().isOk());
        entityManager.flush(); entityManager.clear();
        FlightSegment leg = flightRepository.findById(flight.getId()).orElseThrow().getSegments().getFirst();
        int hidden = sameName.getId().intValue(), shown = free.intValue();

        // Customer views: the services list, the bookable itinerary (detail) and the search.
        mvc.perform(get("/api/v1/flights/{id}/services", flight.getId())).andExpect(status().isOk())
                .andExpect(jsonPath("$[*].id", hasItem(shown))).andExpect(jsonPath("$[*].id", not(hasItem(hidden))));
        mvc.perform(get("/api/v1/flights/{id}", flight.getId())).andExpect(status().isOk())
                .andExpect(jsonPath("$.segments[0].services[*].id", hasItem(shown))).andExpect(jsonPath("$.segments[0].services[*].id", not(hasItem(hidden))))
                .andExpect(jsonPath("$.fares[0].includedServices[*].id", not(hasItem(hidden))));
        mvc.perform(get("/api/v1/flights/search").param("origin", leg.getOriginAirport().getIataCode())
                        .param("destination", leg.getDestinationAirport().getIataCode())
                        .param("departureDate", leg.getDepartureTime().toLocalDate().toString()).param("passengers", "1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.outbound.content[0].segments[0].services[*].id", hasItem(shown)))
                .andExpect(jsonPath("$.outbound.content[0].segments[0].services[*].id", not(hasItem(hidden))));
        // The airline admin still sees (and can detach) every attached service.
        mvc.perform(get("/api/v1/airline-admin/flights/{id}/services", flight.getId()).header("Authorization", c.token)).andExpect(status().isOk())
                .andExpect(jsonPath("$[*].id", hasItems(shown, hidden)));
    }

    // ---------- A-05 / DA-10 (group 4): a short westbound leg ends "earlier" in local time; the UTC columns carry the real order
    @Test
    void aShortWestboundFlightIsAcceptedAndItsUtcColumnsAreFilled() throws Exception {
        Ctx c = ctx();
        Airport bucharest = airport(), paris = airport();
        bucharest.setTimezone("Europe/Bucharest"); paris.setTimezone("Europe/Paris");
        airportRepository.save(bucharest); airportRepository.save(paris);
        LocalDate day = LocalDate.of(LocalDate.now().getYear() + 1, 1, 15); // winter: UTC+2 and UTC+1
        String body = mvc.perform(createFlight(c, "RX601", bucharest, paris, day.atTime(10, 0), day.atTime(9, 30)))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        Flight saved = flightRepository.findById(json.readTree(body).get("id").asLong()).orElseThrow();
        assertEquals(day.atTime(8, 0), saved.getDepartureTimeUtc());
        assertEquals(day.atTime(8, 30), saved.getArrivalTimeUtc());
        assertEquals(day.atTime(8, 0), saved.getSegments().getFirst().getDepartureTimeUtc());
        assertEquals(day.atTime(8, 30), saved.getSegments().getFirst().getArrivalTimeUtc());

        entityManager.flush(); entityManager.clear(); // next request starts with a fresh persistence context
        // Re-timing the itinerary recomputes them.
        Map<String, Object> s = new LinkedHashMap<>();
        s.put("aircraftId", c.aircraft.getId()); s.put("originAirportId", bucharest.getId()); s.put("destinationAirportId", paris.getId());
        s.put("flightNumber", "RX601"); s.put("departureTime", day.atTime(11, 0).toString()); s.put("arrivalTime", day.atTime(10, 45).toString());
        mvc.perform(put("/api/v1/airline-admin/flights/{id}", saved.getId()).header("Authorization", c.token).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("segments", List.of(s), "basePrice", 100, "currency", "EUR")))).andExpect(status().isOk());
        entityManager.flush(); entityManager.clear();
        Flight updated = flightRepository.findById(saved.getId()).orElseThrow();
        assertEquals(day.atTime(9, 0), updated.getDepartureTimeUtc());
        assertEquals(day.atTime(9, 45), updated.getSegments().getFirst().getArrivalTimeUtc());
    }

    // ---------- fixtures
    private record Ctx(Airline airline, Aircraft aircraft, String token) { }

    private Ctx ctx() throws Exception {
        String sfx = UUID.randomUUID().toString().replace("-", "").substring(0, 7).toUpperCase();
        Airline airline = new Airline(); airline.setName("Lists " + sfx); airline.setCode("L" + sfx); airline.setCountry("Romania");
        airline = airlineRepository.save(airline);
        return new Ctx(airline, aircraft(airline, 4), login(user(UserRole.AIRLINE_ADMIN, airline)));
    }

    private Aircraft aircraft(Airline airline, int seats) {
        Aircraft aircraft = new Aircraft(); aircraft.setAirline(airline); aircraft.setModel("Lists aircraft");
        aircraft.setRegistrationNumber("L" + UUID.randomUUID().toString().replace("-", "").substring(0, 9).toUpperCase()); aircraft.setTotalSeats(Math.max(4, seats));
        aircraft = aircraftRepository.save(aircraft);
        for (int i = 1; i <= seats; i++) { AircraftSeat seat = new AircraftSeat(); seat.setAircraft(aircraft); seat.setSeatNumber("A" + i); seat.setCabinClass(CabinClass.ECONOMY); aircraftSeatRepository.save(seat); }
        return aircraft;
    }

    private Flight flight(Ctx c, Aircraft aircraft, int hoursAhead) {
        LocalDateTime dep = LocalDateTime.now(ZoneOffset.UTC).plusHours(hoursAhead).withMinute(0).withSecond(0).withNano(0);
        FlightSegment s = new FlightSegment(); s.setSequenceNumber(1); s.setAirline(c.airline); s.setAircraft(aircraft);
        s.setOriginAirport(airport()); s.setDestinationAirport(airport()); s.setFlightNumber("LS" + (100 + CODES.incrementAndGet() % 9000));
        s.setDepartureTime(dep); s.setArrivalTime(dep.plusHours(2));
        Flight flight = new Flight(); flight.setStatus(FlightStatus.SCHEDULED); flight.setSegments(new ArrayList<>(List.of(s)));
        return flightService.create(flight);
    }

    private void movePast(Flight flight) {
        Flight f = flightRepository.findById(flight.getId()).orElseThrow();
        LocalDateTime past = LocalDateTime.now(ZoneOffset.UTC).minusDays(2).withNano(0);
        f.setDepartureTime(past); f.setArrivalTime(past.plusHours(2));
        f.getSegments().getFirst().setDepartureTime(past); f.getSegments().getFirst().setArrivalTime(past.plusHours(2));
        flightRepository.saveAndFlush(f);
    }

    private FlightFare fare(Flight flight) {
        FlightFare fare = new FlightFare(); fare.setFareName("Basic"); fare.setPrice(new BigDecimal("100.00")); fare.setCurrency("EUR");
        fare.setPersonalItemIncluded(true); fare.setCabinBagIncluded(false); fare.setCheckedBagsIncluded(0); fare.setChangesAllowed(false); fare.setRefundAllowed(false);
        return fareService.create(flight.getId(), fare);
    }

    private void book(Flight flight) {
        FlightFare fare = fare(flight);
        Long seatId = aircraftSeatRepository.findByAircraft_Id(flight.getAircraft().getId()).getFirst().getId();
        bookingService.createBooking(user(UserRole.CUSTOMER, null).getId(), new BookingDtos.CreateRequest(
                List.of(new PassengerDtos.Request("List", "Check", LocalDate.now().minusYears(30), null, "RO", "+40712345678")),
                List.of(new BookingDtos.ItinerarySelection(flight.getId(), fare.getId(),
                        List.of(new BookingDtos.SegmentSelection(flight.getSegments().getFirst().getId(), List.of(new BookingDtos.SeatSelection(0, seatId)))), List.of()))));
    }

    private Addon addon(AddonType type) {
        Addon a = new Addon(); a.setName("Lists " + type + " " + UUID.randomUUID()); a.setPrice(new BigDecimal("10.00")); a.setCurrency("EUR"); a.setAddonType(type);
        if (type == AddonType.BAGGAGE) a.setBaggageWeightKg(23);
        return addonRepository.save(a);
    }

    private void offer(Flight flight, Addon addon) {
        FlightAddonPrice o = addonPriceRepository.findByFlight_IdAndAddon_Id(flight.getId(), addon.getId()).orElseGet(FlightAddonPrice::new);
        o.setFlight(flightRepository.findById(flight.getId()).orElseThrow()); o.setAddon(addon); o.setPrice(new BigDecimal("12.00")); o.setCurrency("EUR");
        addonPriceRepository.save(o);
    }

    private Long ownService(Ctx c) throws Exception {
        String body = mvc.perform(post("/api/v1/airline-admin/services").header("Authorization", c.token).contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("name", "Lounge " + UUID.randomUUID().toString().substring(0, 6), "description", "Lounge access"))))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        return json.readTree(body).get("id").asLong();
    }

    private org.springframework.test.web.servlet.RequestBuilder createFlight(Ctx c, String number, Airport from, Airport to, LocalDateTime dep, LocalDateTime arr) throws Exception {
        Map<String, Object> s = new LinkedHashMap<>();
        s.put("aircraftId", c.aircraft.getId()); s.put("originAirportId", from.getId()); s.put("destinationAirportId", to.getId());
        s.put("flightNumber", number); s.put("departureTime", dep.toString()); s.put("arrivalTime", arr.toString());
        return post("/api/v1/airline-admin/flights").header("Authorization", c.token).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("segments", List.of(s), "basePrice", 100, "currency", "EUR")));
    }

    private Airport airport() {
        StringBuilder code;
        do {
            int value = CODES.getAndIncrement();
            code = new StringBuilder(3);
            for (int i = 0; i < 3; i++) { code.append((char) ('A' + value % 26)); value /= 26; }
        } while (airportRepository.existsByIataCodeIgnoreCase(code.toString()));
        Airport a = new Airport(); a.setName("Lists " + code); a.setIataCode(code.toString()); a.setCity("City " + code); a.setCountry("Romania"); a.setTimezone("UTC");
        return airportRepository.save(a);
    }

    private User user(UserRole role, Airline airline) {
        User u = new User(); u.setFirstName("Account"); u.setLastName("Holder"); u.setEmail("ls-" + UUID.randomUUID() + "@example.com"); u.setPassword(PASSWORD);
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
