package com.flightplatform.backend.service;

import com.flightplatform.backend.entity.*;
import com.flightplatform.backend.repository.*;
import com.flightplatform.backend.dto.UserDtos;
import com.flightplatform.backend.dto.BookingDtos;
import com.flightplatform.backend.dto.PassengerDtos;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import static org.hamcrest.Matchers.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class FlightSearchApiIntegrationTest {
    private static final AtomicInteger AIRPORT_CODE_COUNTER = new AtomicInteger(1);
    @Autowired MockMvc mvc;
    @Autowired AirlineRepository airlineRepository;
    @Autowired AircraftRepository aircraftRepository;
    @Autowired AircraftSeatRepository aircraftSeatRepository;
    @Autowired AirportRepository airportRepository;
    @Autowired FlightRepository flightRepository;
    @Autowired FlightFareService fareService;
    @Autowired FlightSearchService searchService;
    @Autowired ServiceRepository serviceRepository;
    @Autowired FlightServiceAssociationService associationService;
    @Autowired com.flightplatform.backend.service.FlightService flightService;
    @Autowired UserService userService;
    @Autowired BookingService bookingService;
    @Autowired PassengerService passengerService;
    @Autowired BookingSeatService bookingSeatService;
    @Autowired BookingFlightRepository bookingFlightRepository;
    @Autowired BookingRepository bookingRepository;
    @Autowired AddonRepository addonRepository;
    @Autowired FlightAddonPriceRepository flightAddonPriceRepository;
    @Autowired BookingAddonRepository bookingAddonRepository;
    @Autowired PaymentService paymentService;

    @Test
    void calendarAndNearbyAlternativesUsePersistedFaresAndShowEveryMonthDay() throws Exception {
        Airline airline=airline(); Aircraft aircraft=aircraft(airline,4,CabinClass.ECONOMY);
        Airport origin=airport("Calendar origin"),destination=airport("Calendar destination");
        LocalDate firstDate=LocalDate.now().plusDays(10),secondDate=firstDate.plusDays(2),requested=firstDate.plusDays(1);
        Flight first=direct(airline,aircraft,origin,destination,"CAL1",firstDate.atTime(8,0),firstDate.atTime(10,0));
        Flight second=direct(airline,aircraft,origin,destination,"CAL2",secondDate.atTime(9,0),secondDate.atTime(11,0));
        fare(first,"Base ticket","120.00",false,0,false);fare(second,"Base ticket","75.00",false,0,false);
        mvc.perform(get("/api/v1/flights/calendar").param("origin",origin.getIataCode()).param("destination",destination.getIataCode())
                        .param("month",java.time.YearMonth.from(firstDate).toString()).param("passengers","1").param("cabinClass","ECONOMY"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.days.length()").value(java.time.YearMonth.from(firstDate).lengthOfMonth()))
                .andExpect(jsonPath("$.cheapestDate").value(secondDate.toString()))
                .andExpect(jsonPath("$.days[?(@.date=='"+firstDate+"')].cheapestPrice").value(org.hamcrest.Matchers.contains(120.0)));
        mvc.perform(get("/api/v1/flights/alternatives").param("origin",origin.getIataCode()).param("destination",destination.getIataCode())
                        .param("departureDate",requested.toString()).param("passengers","1").param("cabinClass","ECONOMY").param("windowDays","2"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.alternatives.length()").value(2))
                .andExpect(jsonPath("$.alternatives[0].date").value(firstDate.toString()))
                .andExpect(jsonPath("$.alternatives[0].cheapestPrice").value(120.0))
                .andExpect(jsonPath("$.alternatives[1].cheapestPrice").value(75.0));
    }

    @Test
    void searchReturnsDatabaseFaresBaggageCapacityAndRoundTripPage() throws Exception {
        Airline airline = airline();
        Aircraft aircraft = aircraft(airline, 3, CabinClass.ECONOMY);
        Airport origin = airport("Search origin");
        Airport destination = airport("Search destination");
        LocalDate outboundDate = LocalDate.now().plusDays(10);
        LocalDate inboundDate = outboundDate.plusDays(4);
        Flight outbound = direct(airline, aircraft, origin, destination, "OU1", outboundDate.atTime(8, 0), outboundDate.atTime(10, 0));
        Flight inbound = direct(airline, aircraft, destination, origin, "IN1", inboundDate.atTime(17, 0), inboundDate.atTime(19, 0));
        fare(outbound, "Base ticket", "100.00", false, 0, false);
        fare(inbound, "Return Light", "100.00", false, 0, false);
        Service meal = new Service(); meal.setName("Meal " + UUID.randomUUID()); meal.setDescription("Meal service");
        meal = serviceRepository.save(meal);
        associationService.associate(outbound.getId(), meal.getId());
        Service airlineWifi = new Service(); airlineWifi.setName("Airline Wi-Fi " + UUID.randomUUID());
        airlineWifi.setDescription("Internet access on this carrier"); airlineWifi.setAirline(airline);
        airlineWifi = serviceRepository.save(airlineWifi);
        associationService.associate(outbound.getId(), airlineWifi.getId());

        mvc.perform(get("/api/v1/flights/search")
                        .param("origin", origin.getIataCode()).param("destination", destination.getIataCode())
                        .param("departureDate", outboundDate.toString()).param("returnDate", inboundDate.toString())
                        .param("passengers", "2").param("cabinClass", "ECONOMY")
                        .param("maxPrice", "110.00").param("baggageIncluded", "false")
                        .param("sortBy", "CHEAPEST").param("page", "0").param("size", "1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.outbound.totalElements").value(1))
                .andExpect(jsonPath("$.outbound.content[0].segments.length()").value(1))
                .andExpect(jsonPath("$.outbound.content[0].numberOfStops").value(0))
                .andExpect(jsonPath("$.outbound.content[0].lowestPricePerPassenger").value(100.0))
                .andExpect(jsonPath("$.outbound.content[0].lowestTotalPrice").value(200.0))
                .andExpect(jsonPath("$.outbound.content[0].fares.length()").value(1))
                .andExpect(jsonPath("$.outbound.content[0].fares[0].fareName").value("Base ticket"))
                .andExpect(jsonPath("$.outbound.content[0].fares[0].totalPrice").value(200.0))
                .andExpect(jsonPath("$.outbound.content[0].fares[0].cabinBagIncluded").value(false))
                .andExpect(jsonPath("$.outbound.content[0].availableSeats").value(3))
                .andExpect(jsonPath("$.outbound.content[0].fares[0].includedServices[*].name").value(org.hamcrest.Matchers.hasItems(meal.getName(), airlineWifi.getName())))
                .andExpect(jsonPath("$.outbound.content[0].fares[0].includedServices[*].description").value(org.hamcrest.Matchers.hasItems("Meal service", "Internet access on this carrier")))
                .andExpect(jsonPath("$.returnFlights.totalElements").value(1))
                // Meal is attached only to the outbound flight: the return flight does not show it.
                .andExpect(jsonPath("$.returnFlights.content[0].fares[0].includedServices[*].name").value(org.hamcrest.Matchers.not(org.hamcrest.Matchers.hasItem(meal.getName()))))
                .andExpect(jsonPath("$.recommendations.cheapest.itineraryId").value(outbound.getId()));
    }

    @Test
    void descriptiveServicesAreResolvedPerOperatingSegmentWithoutLeakingPrivateServices() throws Exception {
        Airline firstCarrier = airline();
        Airline secondCarrier = airline();
        Aircraft firstAircraft = aircraft(firstCarrier, 4, CabinClass.ECONOMY);
        Aircraft secondAircraft = aircraft(secondCarrier, 4, CabinClass.ECONOMY);
        Airport origin = airport("Service route origin"), hub = airport("Service route hub"), destination = airport("Service route destination");
        LocalDate date = LocalDate.now().plusDays(14);
        Flight flight = connecting(firstCarrier, secondCarrier, firstAircraft, secondAircraft, origin, hub, destination,
                date.atTime(8, 0), date.atTime(9, 30), date.atTime(11, 0), date.atTime(12, 30));
        fare(flight, "Base ticket", "120.00", false, 0, false);

        Service global = new Service(); global.setName("Global service " + UUID.randomUUID()); global.setDescription("Available on every flight");
        global = serviceRepository.save(global);
        Service firstPrivate = new Service(); firstPrivate.setName("First carrier service " + UUID.randomUUID());
        firstPrivate.setAirline(firstCarrier); firstPrivate = serviceRepository.save(firstPrivate);
        Service secondPrivate = new Service(); secondPrivate.setName("Second carrier service " + UUID.randomUUID());
        secondPrivate.setAirline(secondCarrier); secondPrivate = serviceRepository.save(secondPrivate);
        // Only attached services are shown (as GET /flights/{id}/services); each leg shows shared ones and its carrier's own.
        for (Service attached : List.of(global, firstPrivate, secondPrivate)) associationService.associate(flight.getId(), attached.getId());
        Service unattached = new Service(); unattached.setName("Unattached service " + UUID.randomUUID()); unattached = serviceRepository.save(unattached);
        Service unattachedFirst = new Service(); unattachedFirst.setName("Unattached carrier service " + UUID.randomUUID());
        unattachedFirst.setAirline(firstCarrier); unattachedFirst = serviceRepository.save(unattachedFirst);

        var response = searchService.search(new com.flightplatform.backend.dto.FlightSearchDtos.Criteria(
                origin.getIataCode(), destination.getIataCode(), date, null, 1, CabinClass.ECONOMY,
                null, null, null, null, null, null, null, null, null, null, null,
                com.flightplatform.backend.dto.FlightSearchDtos.SortBy.EARLIEST_DEPARTURE, 0, 20));
        var itinerary = response.outbound().content().stream().filter(item -> item.itineraryId().equals(flight.getId())).findFirst().orElseThrow();
        List<Long> firstServiceIds = itinerary.segments().get(0).services().stream().map(item -> item.id()).toList();
        List<Long> secondServiceIds = itinerary.segments().get(1).services().stream().map(item -> item.id()).toList();
        assertTrue(firstServiceIds.containsAll(List.of(global.getId(), firstPrivate.getId())));
        assertFalse(firstServiceIds.contains(secondPrivate.getId()));
        assertTrue(secondServiceIds.containsAll(List.of(global.getId(), secondPrivate.getId())));
        assertFalse(secondServiceIds.contains(firstPrivate.getId()));
        assertFalse(firstServiceIds.contains(unattached.getId()) || secondServiceIds.contains(unattached.getId()), "unattached shared service hidden");
        assertFalse(firstServiceIds.contains(unattachedFirst.getId()), "unattached own service hidden");
        assertTrue(itinerary.fares().getFirst().includedServices().stream().map(item -> item.id())
                .collect(java.util.stream.Collectors.toSet()).containsAll(List.of(global.getId(), firstPrivate.getId(), secondPrivate.getId())));
    }

    @Test
    void combinedFiltersAndSortingSelectTheMatchingConnectingItinerary() throws Exception {
        Airline first = airline(); Airline second = airline();
        Aircraft firstAircraft = aircraft(first, 4, CabinClass.ECONOMY);
        Aircraft secondAircraft = aircraft(second, 4, CabinClass.ECONOMY);
        Airport origin = airport("Filter origin"), hub = airport("Filter hub"), destination = airport("Filter destination");
        LocalDate date = LocalDate.now().plusDays(12);
        Flight connection = connecting(first, second, firstAircraft, secondAircraft, origin, hub, destination,
                date.atTime(8, 0), date.atTime(9, 30), date.atTime(11, 0), date.atTime(12, 30));
        fare(connection, "Checked bag", "90.00", true, 1, true);
        Flight direct = direct(first, firstAircraft, origin, destination, "DR1", date.atTime(9, 0), date.atTime(11, 0));
        fare(direct, "Direct fare", "70.00", true, 1, true);

        mvc.perform(get("/api/v1/flights").param("origin", origin.getIataCode()).param("destination", destination.getIataCode())
                        .param("departureDate", date.toString()).param("passengers", "1").param("cabinClass", "ECONOMY")
                        .param("stops", "ONE_STOP").param("airlineId", second.getId().toString())
                        .param("departureTimeRange", "MORNING").param("arrivalTimeRange", "AFTERNOON")
                        .param("maxLayoverMinutes", "120")
                        .param("maxDurationMinutes", "300").param("sortBy", "SHORTEST_DURATION"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.outbound.totalElements").value(1))
                .andExpect(jsonPath("$.outbound.content[0].itineraryId").value(connection.getId()))
                .andExpect(jsonPath("$.outbound.content[0].numberOfStops").value(1))
                .andExpect(jsonPath("$.outbound.content[0].segments.length()").value(2))
                .andExpect(jsonPath("$.outbound.content[0].layovers[0].durationMinutes").value(90))
                .andExpect(jsonPath("$.outbound.content[0].fares[0].checkedBagsIncluded").value(0));
    }

    @Test
    void comparisonIsStructuredAndRejectsMoreThanFourIds() throws Exception {
        Airline airline = airline(); Aircraft aircraft = aircraft(airline, 4, CabinClass.ECONOMY);
        Airport origin = airport("Compare origin"), destination = airport("Compare destination");
        LocalDate date = LocalDate.now().plusDays(15);
        Flight one = direct(airline, aircraft, origin, destination, "CMP1", date.atTime(8, 0), date.atTime(10, 0));
        Flight two = direct(airline, aircraft, origin, destination, "CMP2", date.atTime(9, 0), date.atTime(10, 30));
        Flight three = direct(airline, aircraft, origin, destination, "CMP3", date.atTime(10, 0), date.atTime(11, 0));
        Flight four = direct(airline, aircraft, origin, destination, "CMP4", date.atTime(11, 0), date.atTime(12, 0));
        fare(one, "Option one", "100.00", false, 0, false); fare(two, "Option two", "125.00", true, 1, true);
        fare(three, "Option three", "130.00", true, 1, true); fare(four, "Option four", "140.00", true, 1, true);

        mvc.perform(get("/api/v1/flights/compare").param("ids", one.getId() + "," + two.getId() + "," + three.getId() + "," + four.getId()).param("passengers", "2"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.itineraries.length()").value(4))
                .andExpect(jsonPath("$.itineraries[0].fares[0].totalPrice").value(200.0))
                .andExpect(jsonPath("$.itineraries[1].fares[0].checkedBagsIncluded").value(0))
                .andExpect(jsonPath("$.comparisonBasis", not(emptyOrNullString())));

        mvc.perform(get("/api/v1/flights/compare").param("ids", "1,2,3,4,5"))
                .andExpect(status().isUnprocessableEntity());
        mvc.perform(get("/api/v1/flights/compare").param("ids", one.getId() + ",999999"))
                .andExpect(status().isNotFound());
    }

    @Test
    void excludesConnectingRowsWithInvalidLayoverAndRejectsInvalidSearchInputs() throws Exception {
        Airline airline = airline(); Aircraft aircraft = aircraft(airline, 2, CabinClass.ECONOMY);
        Airport origin = airport("Validation origin"), hub = airport("Validation hub"), destination = airport("Validation destination");
        LocalDate date = LocalDate.now().plusDays(20);
        Flight invalid = rawConnecting(airline, aircraft, origin, hub, destination, date.atTime(8, 0), date.atTime(9, 0),
                date.atTime(9, 29), date.atTime(10, 0));
        fare(invalid, "Invalid itinerary fare", "50.00", true, 1, true);

        mvc.perform(get("/api/v1/flights").param("origin", origin.getIataCode()).param("destination", destination.getIataCode())
                        .param("departureDate", date.toString()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.outbound.totalElements").value(0));
        mvc.perform(get("/api/v1/flights").param("origin", origin.getIataCode()).param("destination", origin.getIataCode())
                        .param("departureDate", date.toString()))
                .andExpect(status().isUnprocessableEntity());
        mvc.perform(get("/api/v1/flights").param("origin", origin.getIataCode()).param("destination", destination.getIataCode())
                        .param("departureDate", LocalDate.now().minusDays(1).toString()))
                .andExpect(status().isUnprocessableEntity());
        mvc.perform(get("/api/v1/flights").param("origin", origin.getIataCode()).param("destination", destination.getIataCode())
                        .param("departureDate", date.toString()).param("passengers", "10"))
                .andExpect(status().isUnprocessableEntity());
    }

    @Test
    void detailEndpointReturnsOnlyAValidBookableItinerary() throws Exception {
        Airline airline = airline(); Aircraft aircraft = aircraft(airline, 2, CabinClass.BUSINESS);
        Airport origin = airport("Detail origin"), destination = airport("Detail destination");
        LocalDate date = LocalDate.now().plusDays(25);
        Flight flight = direct(airline, aircraft, origin, destination, "DT1", date.atTime(8, 0), date.atTime(10, 0));
        fare(flight, "Business", "230.00", true, 2, true);
        mvc.perform(get("/api/v1/flights/{id}", flight.getId()).param("passengers", "2").param("cabinClass", "BUSINESS"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.itineraryId").value(flight.getId()))
                .andExpect(jsonPath("$.availableSeats").value(2)).andExpect(jsonPath("$.cabinAvailability[0].cabinClass").value("BUSINESS"));
    }

    @Test
    void paginationAndPriceSortingAreAppliedAfterCombinedSearchFilters() throws Exception {
        Airline airline = airline(); Aircraft aircraft = aircraft(airline, 2, CabinClass.ECONOMY);
        Airport origin = airport("Paging origin"), destination = airport("Paging destination");
        LocalDate date = LocalDate.now().plusDays(28);
        Flight cheap = direct(airline, aircraft, origin, destination, "PG1", date.atTime(8, 0), date.atTime(10, 0));
        Flight expensive = direct(airline, aircraft, origin, destination, "PG2", date.atTime(8, 30), date.atTime(9, 30));
        fare(cheap, "Cheap", "80.00", false, 0, false); fare(expensive, "Expensive", "140.00", true, 1, true);

        mvc.perform(get("/api/v1/flights").param("origin", origin.getIataCode()).param("destination", destination.getIataCode())
                        .param("departureDate", date.toString()).param("sortBy", "CHEAPEST").param("page", "0").param("size", "1"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.outbound.totalElements").value(2))
                .andExpect(jsonPath("$.outbound.totalPages").value(2)).andExpect(jsonPath("$.outbound.first").value(true))
                .andExpect(jsonPath("$.outbound.content[0].itineraryId").value(cheap.getId()))
                .andExpect(jsonPath("$.recommendations.cheapest.itineraryId").value(cheap.getId()))
                .andExpect(jsonPath("$.recommendations.shortest.itineraryId").value(expensive.getId()))
                .andExpect(jsonPath("$.recommendations.bestValue.itineraryId").value(cheap.getId()))
                .andExpect(jsonPath("$.recommendations.bestValueFormula", not(emptyOrNullString())));
        mvc.perform(get("/api/v1/flights").param("origin", origin.getIataCode()).param("destination", destination.getIataCode())
                        .param("departureDate", date.toString()).param("sortBy", "CHEAPEST").param("page", "1").param("size", "1"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.outbound.last").value(true))
                .andExpect(jsonPath("$.outbound.content[0].itineraryId").value(expensive.getId()));
    }

    @Test
    void excludesCancelledFlightsAndItinerariesWithoutEnoughRemainingSeats() throws Exception {
        Airline airline = airline(); Aircraft aircraft = aircraft(airline, 1, CabinClass.ECONOMY);
        Airport origin = airport("Capacity origin"), destination = airport("Capacity destination");
        LocalDate date = LocalDate.now().plusDays(30);
        Flight flight = direct(airline, aircraft, origin, destination, "FU1", date.atTime(8, 0), date.atTime(10, 0));
        FlightFare fare = fare(flight, "Seat fare", "100.00", false, 0, false);
        Aircraft cancelledAircraft = aircraft(airline, 2, CabinClass.ECONOMY);
        Flight cancelled = direct(airline, cancelledAircraft, origin, destination, "CN1", date.atTime(9, 0), date.atTime(11, 0));
        fare(cancelled, "Cancelled fare", "50.00", true, 1, true);
        // DA-5: fares are configured while the flight is open; the cancellation comes afterwards.
        cancelled.setStatus(FlightStatus.CANCELLED); flightRepository.save(cancelled);
        User customer = new User(); customer.setFirstName("Search"); customer.setLastName("Customer");
        customer.setEmail("search-" + UUID.randomUUID() + "@example.com"); customer.setPassword("ValidPassword123!");
        customer.setRole(UserRole.CUSTOMER); customer = userService.create(customer);
        Booking booking = bookingService.createBooking(customer.getId(), List.of(fare.getId()), "EUR");
        Passenger passenger = new Passenger(); passenger.setFirstName("Test"); passenger.setLastName("Passenger");
        passenger.setDateOfBirth(LocalDate.of(1990, 1, 1)); passenger.setPhoneNumber("+40721234567"); passenger = passengerService.create(booking.getId(), passenger);
        BookingFlight bookingFlight = bookingFlightRepository.findByBooking_Id(booking.getId()).getFirst();
        AircraftSeat seat = aircraftSeatRepository.findByAircraft_Id(aircraft.getId()).getFirst();
        bookingSeatService.reserveSeat(bookingFlight.getId(), flight.getSegments().getFirst().getId(), passenger.getId(), seat.getId(), BigDecimal.ZERO);

        mvc.perform(get("/api/v1/flights").param("origin", origin.getIataCode()).param("destination", destination.getIataCode())
                        .param("departureDate", date.toString()).param("passengers", "1"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.outbound.totalElements").value(0));
    }

    @Test
    void createsAndConfirmsAtomicBookingWithPerPassengerSeatsAndAddonSnapshot() {
        Airline airline = airline();
        Aircraft aircraft = aircraft(airline, 2, CabinClass.ECONOMY);
        Airport origin = airport("Booking origin"), destination = airport("Booking destination");
        LocalDate date = LocalDate.now().plusDays(20);
        Flight flight = direct(airline, aircraft, origin, destination, "BK1", date.atTime(8, 0), date.atTime(10, 0));
        FlightFare fare = fare(flight, "Standard", "100.00", true, 1, true);
        Addon addon = new Addon(); addon.setName("Booking add-on " + UUID.randomUUID());
        addon.setDescription("Snapshot test"); addon.setPrice(new BigDecimal("10.00")); addon.setCurrency("EUR");
        addon = addonRepository.save(addon);
        FlightAddonPrice addonOffer = new FlightAddonPrice(); addonOffer.setFlight(flight); addonOffer.setAddon(addon);
        addonOffer.setPrice(new BigDecimal("10.00")); addonOffer.setCurrency("EUR"); flightAddonPriceRepository.save(addonOffer);

        User customer = new User(); customer.setFirstName("Booking"); customer.setLastName("Customer");
        customer.setEmail("booking-" + UUID.randomUUID() + "@example.com"); customer.setPassword("ValidPassword123!");
        customer.setRole(UserRole.CUSTOMER); customer = userService.create(customer);
        List<AircraftSeat> aircraftSeats = aircraftSeatRepository.findByAircraft_Id(aircraft.getId());
        Long segmentId = flight.getSegments().getFirst().getId();
        BookingDtos.CreateRequest request = new BookingDtos.CreateRequest(
                List.of(new PassengerDtos.Request("Ada", "Lovelace", LocalDate.now().minusYears(35), null, "GB", "+44 7700 900123"),
                        new PassengerDtos.Request("Charles", "Babbage", LocalDate.now().minusYears(48), null, "GB", "+44 7700 900124")),
                List.of(new BookingDtos.ItinerarySelection(flight.getId(), fare.getId(),
                        List.of(new BookingDtos.SegmentSelection(segmentId,
                                List.of(new BookingDtos.SeatSelection(0, aircraftSeats.get(0).getId()),
                                        new BookingDtos.SeatSelection(1, aircraftSeats.get(1).getId())))),
                        List.of(new BookingDtos.AddonSelection(addon.getId(), 0, 1)))));

        Booking booking = bookingService.createBooking(customer.getId(), request);

        assertEquals(BookingStatus.PENDING, booking.getStatus());
        // 2 x 100 fare + 10 add-on + 2 x 8.00 standard seat (check-in phase 1: every seat has a price)
        assertEquals(new BigDecimal("226.00"), booking.getTotalPrice());
        addonOffer.setPrice(new BigDecimal("40.00")); flightAddonPriceRepository.save(addonOffer);
        assertEquals(new BigDecimal("10.00"), bookingAddonRepository.findByBookingFlight_Id(
                bookingFlightRepository.findByBooking_Id(booking.getId()).getFirst().getId()).getFirst().getPriceAtBooking());
        assertEquals(new BigDecimal("226.00"), bookingRepository.findById(booking.getId()).orElseThrow().getTotalPrice());
        assertTrue(booking.getExpiresAt().isAfter(LocalDateTime.now()));
        var seatMap = bookingSeatService.getSeatMap(flight.getId(), segmentId);
        assertTrue(seatMap.seats().stream().filter(s -> aircraftSeats.stream()
                .anyMatch(selected -> selected.getId().equals(s.aircraftSeatId()))).noneMatch(s -> s.available()));

        Payment payment = paymentService.createPayment(booking.getId(), PaymentMethod.CARD);
        assertEquals(new BigDecimal("226.00"), payment.getAmount());
        Payment completed = paymentService.processSimulatedPayment(payment.getId(), true);

        assertEquals(PaymentStatus.COMPLETED, completed.getStatus());
        assertEquals(BookingStatus.CONFIRMED, booking.getStatus());
        assertNotNull(booking.getBookingReference());
    }

    @Test
    void publicRecommendationsUseDatabaseItinerariesAndJavaFallbackExplanations() throws Exception {
        Airline airline = airline(); Aircraft aircraft = aircraft(airline, 3, CabinClass.ECONOMY);
        Airport origin = airport("Recommendation origin"), destination = airport("Recommendation destination");
        LocalDate date = LocalDate.now().plusDays(24);
        Flight flight = direct(airline, aircraft, origin, destination, "RC1", date.atTime(9, 0), date.atTime(11, 0));
        fare(flight, "Checked fare", "120.00", true, 1, true);

        mvc.perform(post("/api/v1/flights/recommendations").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"origin\":\"" + origin.getIataCode() + "\",\"destination\":\"" + destination.getIataCode()
                                + "\",\"departureDate\":\"" + date + "\",\"passengers\":1,\"priority\":\"CHEAPEST\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.recommendations.length()").value(1))
                .andExpect(jsonPath("$.recommendations[0].itineraryId").value(flight.getId()))
                .andExpect(jsonPath("$.recommendations[0].rank").value(1))
                .andExpect(jsonPath("$.recommendations[0].categories").value(hasItem("CHEAPEST")))
                .andExpect(jsonPath("$.recommendations[0].selectedFare.fare.pricePerPassenger").value(120.0))
                .andExpect(jsonPath("$.recommendations[0].explanation.source").value("JAVA"));
    }

    private Airline airline() {
        String suffix = UUID.randomUUID().toString().replace("-", "").substring(0, 7).toUpperCase();
        Airline value = new Airline(); value.setName("Search airline " + suffix); value.setCode("S" + suffix); value.setCountry("Romania");
        return airlineRepository.save(value);
    }

    private Aircraft aircraft(Airline airline, int seatCount, CabinClass cabin) {
        Aircraft value = new Aircraft(); value.setAirline(airline); value.setModel("Search aircraft");
        value.setRegistrationNumber("R" + UUID.randomUUID().toString().replace("-", "").substring(0, 9).toUpperCase()); value.setTotalSeats(seatCount);
        value = aircraftRepository.save(value);
        for (int i = 1; i <= seatCount; i++) {
            AircraftSeat seat = new AircraftSeat(); seat.setAircraft(value); seat.setSeatNumber("S" + i); seat.setCabinClass(cabin);
            aircraftSeatRepository.save(seat);
        }
        return value;
    }

    private Airport airport(String name) {
        int value = AIRPORT_CODE_COUNTER.getAndIncrement();
        StringBuilder code = new StringBuilder(3);
        for (int index = 0; index < 3; index++) { code.append((char) ('A' + value % 26)); value /= 26; }
        Airport airport = new Airport(); airport.setName(name); airport.setIataCode(code.toString()); airport.setCity("Test City"); airport.setCountry("Romania");
        return airportRepository.save(airport);
    }

    private Flight direct(Airline airline, Aircraft aircraft, Airport origin, Airport destination, String number,
                          LocalDateTime departure, LocalDateTime arrival) {
        FlightSegment segment = segment(1, airline, aircraft, origin, destination, number, departure, arrival);
        Flight flight = new Flight(); flight.setSegments(List.of(segment)); flight.setStatus(FlightStatus.SCHEDULED);
        return flightService.create(flight);
    }

    private Flight connecting(Airline first, Airline second, Aircraft firstAircraft, Aircraft secondAircraft,
                              Airport origin, Airport hub, Airport destination, LocalDateTime departure,
                              LocalDateTime firstArrival, LocalDateTime secondDeparture, LocalDateTime arrival) {
        Flight flight = new Flight(); flight.setStatus(FlightStatus.SCHEDULED);
        flight.setSegments(List.of(segment(1, first, firstAircraft, origin, hub, "LEG1", departure, firstArrival),
                segment(2, second, secondAircraft, hub, destination, "LEG2", secondDeparture, arrival)));
        return flightService.create(flight);
    }

    private Flight rawConnecting(Airline airline, Aircraft aircraft, Airport origin, Airport hub, Airport destination,
                                 LocalDateTime departure, LocalDateTime firstArrival, LocalDateTime secondDeparture,
                                 LocalDateTime arrival) {
        Flight flight = new Flight(); flight.setAirline(airline); flight.setAircraft(aircraft); flight.setOriginAirport(origin);
        flight.setDestinationAirport(destination); flight.setFlightNumber("INV1"); flight.setDepartureTime(departure); flight.setArrivalTime(arrival);
        flight.setNumberOfStops(1); flight.setItineraryComplete(true); flight.setStatus(FlightStatus.SCHEDULED);
        List<FlightSegment> segments = List.of(segment(1, airline, aircraft, origin, hub, "BAD1", departure, firstArrival),
                segment(2, airline, aircraft, hub, destination, "BAD2", secondDeparture, arrival));
        segments.forEach(segment -> segment.setFlight(flight)); flight.setSegments(segments);
        return flightRepository.saveAndFlush(flight);
    }

    private static FlightSegment segment(int order, Airline airline, Aircraft aircraft, Airport origin, Airport destination,
                                         String number, LocalDateTime departure, LocalDateTime arrival) {
        FlightSegment value = new FlightSegment(); value.setSequenceNumber(order); value.setAirline(airline); value.setAircraft(aircraft);
        value.setOriginAirport(origin); value.setDestinationAirport(destination); value.setFlightNumber(number);
        value.setDepartureTime(departure); value.setArrivalTime(arrival); return value;
    }

    private FlightFare fare(Flight flight, String name, String price, boolean cabinBag, int checkedBags, boolean changes) {
        FlightFare fare = new FlightFare(); fare.setFareName(name); fare.setPrice(new BigDecimal(price)); fare.setCurrency("EUR");
        fare.setPersonalItemIncluded(true); fare.setCabinBagIncluded(cabinBag); fare.setCheckedBagsIncluded(checkedBags);
        fare.setCheckedBagWeightKg(checkedBags == 0 ? null : new BigDecimal("20.00")); fare.setChangesAllowed(changes); fare.setRefundAllowed(changes);
        return fareService.create(flight.getId(), fare);
    }
}
