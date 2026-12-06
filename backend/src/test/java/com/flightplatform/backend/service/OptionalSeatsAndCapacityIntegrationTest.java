package com.flightplatform.backend.service;

import com.flightplatform.backend.dto.BookingDtos;
import com.flightplatform.backend.dto.BookingSeatDtos;
import com.flightplatform.backend.dto.FlightSearchDtos;
import com.flightplatform.backend.dto.PassengerDtos;
import com.flightplatform.backend.entity.*;
import com.flightplatform.backend.exception.BusinessRuleException;
import com.flightplatform.backend.repository.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Check-in phase 1 (docs/features/checkin-design.md): seats are optional and priced at purchase,
 * and the cabin capacity counts every passenger, with or without a seat.
 */
@SpringBootTest
@Transactional
class OptionalSeatsAndCapacityIntegrationTest {
    private static final AtomicInteger CODES = new AtomicInteger(13_000);

    @Autowired AirlineRepository airlineRepository;
    @Autowired AircraftRepository aircraftRepository;
    @Autowired AircraftSeatRepository aircraftSeatRepository;
    @Autowired AirportRepository airportRepository;
    @Autowired FlightFareService fareService;
    @Autowired com.flightplatform.backend.service.FlightService flightService;
    @Autowired UserService userService;
    @Autowired BookingService bookingService;
    @Autowired BookingRepository bookingRepository;
    @Autowired BookingFlightRepository bookingFlightRepository;
    @Autowired BookingSeatRepository bookingSeatRepository;
    @Autowired BookingSeatService bookingSeatService;
    @Autowired PassengerService passengerService;
    @Autowired PassengerRepository passengerRepository;
    @Autowired BookingAddonService bookingAddonService;
    @Autowired BookingAddonRepository bookingAddonRepository;
    @Autowired AddonRepository addonRepository;
    @Autowired FlightAddonPriceRepository flightAddonPriceRepository;
    @Autowired PaymentService paymentService;
    @Autowired FlightSearchService flightSearchService;

    // ---------- seats are optional at purchase

    @Test
    void aBookingWithoutAnySeatIsCreatedAndPricedWithoutSeats() {
        Fixture f = fixture(4, 0);

        Booking booking = bookingService.createBooking(customer().getId(), request(2, itinerary(f, List.of(), List.of())));

        assertEquals(BookingStatus.PENDING, booking.getStatus());
        assertTrue(bookingSeatRepository.findByBookingFlight_Booking_Id(booking.getId()).isEmpty());
        assertMoney("200.00", booking.getTotalPrice());
        assertEquals(CabinClass.ECONOMY, bookingFlightRepository.findByBooking_Id(booking.getId()).getFirst().getCabinClass());
    }

    @Test
    void aBookingWithSeatsForOnlySomePassengersIsCreated() {
        Fixture f = fixture(4, 0);

        Booking booking = bookingService.createBooking(customer().getId(),
                request(2, itinerary(f, List.of(seat(0, f.economy.get(0))), List.of())));

        assertEquals(1, bookingSeatRepository.findByBookingFlight_Booking_Id(booking.getId()).size());
    }

    @Test
    void aPassengerCannotReceiveTwoSeatsOnTheSameSegment() {
        Fixture f = fixture(4, 0);

        assertThrows(BusinessRuleException.class, () -> bookingService.createBooking(customer().getId(),
                request(2, itinerary(f, List.of(seat(0, f.economy.get(0)), seat(0, f.economy.get(1))), List.of()))));
    }

    @Test
    void paymentConfirmsABookingWithoutSeats() {
        Fixture f = fixture(4, 0);
        Booking booking = bookingService.createBooking(customer().getId(), request(1, itinerary(f, List.of(), List.of())));

        Payment payment = paymentService.createPayment(booking.getId(), PaymentMethod.CARD);
        paymentService.processSimulatedPayment(payment.getId(), true);

        assertEquals(BookingStatus.CONFIRMED, bookingRepository.findById(booking.getId()).orElseThrow().getStatus());
    }

    // ---------- every seat has a price: standard price of the aircraft + surcharge

    @Test
    void aSeatCostsTheStandardSeatPricePlusItsSurcharge() {
        Fixture f = fixture(4, 0);
        AircraftSeat legroom = special(f.economy.get(1), SeatCategory.EXTRA_LEGROOM, "17.00");

        Booking booking = bookingService.createBooking(customer().getId(),
                request(2, itinerary(f, List.of(seat(0, f.economy.get(0)), seat(1, legroom)), List.of())));

        List<BookingSeat> seats = bookingSeatRepository.findByBookingFlight_Booking_Id(booking.getId());
        assertMoney("8.00", priceOf(seats, f.economy.get(0)));
        assertMoney("25.00", priceOf(seats, legroom));
        assertMoney("233.00", booking.getTotalPrice()); // 2 x 100 fare + 8 + 25
    }

    @Test
    void priorityBoardingMakesTheStandardSeatFreeAndLeavesOnlyTheSurcharge() {
        Fixture f = fixture(4, 0);
        AircraftSeat legroom = special(f.economy.get(2), SeatCategory.EXTRA_LEGROOM, "17.00");
        Addon priority = priorityAddon(f.flight, "15.00");

        Booking booking = bookingService.createBooking(customer().getId(), request(3, itinerary(f,
                List.of(seat(0, f.economy.get(0)), seat(1, f.economy.get(1)), seat(2, legroom)),
                List.of(new BookingDtos.AddonSelection(priority.getId(), 0, 1), new BookingDtos.AddonSelection(priority.getId(), 2, 1)))));

        List<BookingSeat> seats = bookingSeatRepository.findByBookingFlight_Booking_Id(booking.getId());
        assertMoney("0.00", priceOf(seats, f.economy.get(0)));  // priority, standard seat
        assertMoney("8.00", priceOf(seats, f.economy.get(1)));  // no priority
        assertMoney("17.00", priceOf(seats, legroom));          // priority, special seat: surcharge only
        assertMoney("355.00", booking.getTotalPrice());         // 300 fares + 30 priority + 0 + 8 + 17
    }

    @Test
    void theQuoteUsesTheSameSeatPricesAsTheBooking() {
        Fixture f = fixture(4, 0);
        AircraftSeat legroom = special(f.economy.get(2), SeatCategory.EXTRA_LEGROOM, "17.00");
        Addon priority = priorityAddon(f.flight, "15.00");
        BookingDtos.CreateRequest request = request(3, itinerary(f,
                List.of(seat(0, f.economy.get(0)), seat(1, f.economy.get(1)), seat(2, legroom)),
                List.of(new BookingDtos.AddonSelection(priority.getId(), 0, 1), new BookingDtos.AddonSelection(priority.getId(), 2, 1))));

        BookingDtos.QuoteResponse quote = bookingService.quote(request);

        assertMoney("355.00", quote.total());
        assertMoney("25.00", quote.lines().stream().filter(line -> "SEAT".equals(line.kind()))
                .map(BookingDtos.QuoteLine::amount).reduce(BigDecimal.ZERO, BigDecimal::add));
        assertMoney(quote.total().toPlainString(), bookingService.createBooking(customer().getId(), request).getTotalPrice());
    }

    @Test
    void theSeatMapShowsTheFullPriceTheSurchargeAndThePriorityPrice() {
        Fixture f = fixture(4, 0);
        AircraftSeat legroom = special(f.economy.get(1), SeatCategory.EXTRA_LEGROOM, "17.00");

        BookingSeatDtos.SeatMapResponse map = bookingSeatService.getSeatMap(f.flight.getId(), f.segmentId());

        BookingSeatDtos.SeatAvailability standard = seatOnMap(map, f.economy.get(0));
        BookingSeatDtos.SeatAvailability special = seatOnMap(map, legroom);
        assertMoney("8.00", standard.price());
        assertMoney("0.00", standard.surcharge());
        assertMoney("0.00", standard.priorityPrice());
        assertMoney("25.00", special.price());
        assertMoney("17.00", special.surcharge());
        assertMoney("17.00", special.priorityPrice());
    }

    @Test
    void aSeatReservedAfterCreationIsPricedOnTheServerAndPriorityRepricesIt() {
        Fixture f = fixture(4, 0);
        Addon priority = priorityAddon(f.flight, "15.00");
        Booking booking = bookingService.createBooking(customer().getId(), request(1, itinerary(f, List.of(), List.of())));
        BookingFlight bookingFlight = bookingFlightRepository.findByBooking_Id(booking.getId()).getFirst();
        Passenger passenger = passengerRepository.findByBooking_Id(booking.getId()).getFirst();

        BookingSeat seat = bookingSeatService.reserveSeat(bookingFlight.getId(), f.segmentId(), passenger.getId(),
                f.economy.get(0).getId(), BigDecimal.ZERO);
        assertMoney("8.00", seat.getSeatPrice());

        BookingAddon line = bookingAddonService.add(bookingFlight.getId(), priority.getId(), passenger.getId(), 1);
        assertMoney("0.00", bookingSeatRepository.findById(seat.getId()).orElseThrow().getSeatPrice());
        assertMoney("115.00", bookingRepository.findById(booking.getId()).orElseThrow().getTotalPrice());

        bookingAddonService.remove(booking.getId(), line.getId());
        assertMoney("8.00", bookingSeatRepository.findById(seat.getId()).orElseThrow().getSeatPrice());
        assertMoney("108.00", bookingRepository.findById(booking.getId()).orElseThrow().getTotalPrice());
    }

    // ---------- capacity: passengers without a seat count in their direction's cabin

    @Test
    void passengersWithoutSeatsUseUpTheCabinCapacity() {
        Fixture f = fixture(2, 1);
        bookingService.createBooking(customer().getId(), request(2, itinerary(f, List.of(), List.of())));

        BusinessRuleException full = assertThrows(BusinessRuleException.class, () ->
                bookingService.createBooking(customer().getId(), request(1, itinerary(f, List.of(), List.of()))));
        assertTrue(full.getMessage().toLowerCase().contains("cabin"), full.getMessage());

        // the business cabin is still free and a passenger who chooses a business seat is counted there
        Booking business = bookingService.createBooking(customer().getId(),
                request(1, itinerary(f, List.of(seat(0, f.business.get(0))), List.of())));
        assertEquals(BookingStatus.PENDING, business.getStatus());
    }

    @Test
    void aSeatlessPassengerCannotTakeAnEconomySeatThatIsPhysicallyFree() {
        Fixture f = fixture(2, 0);
        bookingService.createBooking(customer().getId(), request(2, itinerary(f, List.of(), List.of())));

        // the two economy seats look free on the map, but both are needed by the passengers already booked
        assertThrows(BusinessRuleException.class, () -> bookingService.createBooking(customer().getId(),
                request(1, itinerary(f, List.of(seat(0, f.economy.get(0))), List.of()))));
    }

    @Test
    void searchCountsPassengersWithoutSeats() {
        Fixture f = fixture(2, 1);
        bookingService.createBooking(customer().getId(), request(2, itinerary(f, List.of(), List.of())));

        FlightSearchDtos.ItineraryResponse itinerary = flightSearchService.getBookableItinerary(f.flight.getId(), 1, null);

        assertEquals(List.of(new FlightSearchDtos.CabinAvailability(CabinClass.BUSINESS, 1)), itinerary.cabinAvailability());
        assertEquals(1, itinerary.availableSeats());
        assertThrows(BusinessRuleException.class, () -> flightSearchService.getBookableItinerary(f.flight.getId(), 1, CabinClass.ECONOMY));
    }

    @Test
    void addingAPassengerToAPendingBookingRespectsTheCabinCapacity() {
        Fixture f = fixture(2, 0);
        Booking booking = bookingService.createBooking(customer().getId(), request(1, itinerary(f, List.of(), List.of())));
        bookingService.createBooking(customer().getId(), request(1, itinerary(f, List.of(), List.of())));

        // (the service transaction is rolled back in production; here it joins the test transaction)
        BusinessRuleException full = assertThrows(BusinessRuleException.class, () -> passengerService.create(booking.getId(), passenger("Extra")));
        assertTrue(full.getMessage().contains("cabin is full"), full.getMessage());
    }

    @Test
    void movingFromABusinessSeatToAnEconomySeatRespectsTheEconomyCapacity() {
        Fixture f = fixture(2, 1);
        Booking business = bookingService.createBooking(customer().getId(),
                request(1, itinerary(f, List.of(seat(0, f.business.get(0))), List.of())));
        bookingService.createBooking(customer().getId(), request(2, itinerary(f, List.of(), List.of())));
        BookingFlight bookingFlight = bookingFlightRepository.findByBooking_Id(business.getId()).getFirst();
        Passenger passenger = passengerRepository.findByBooking_Id(business.getId()).getFirst();

        assertThrows(BusinessRuleException.class, () -> bookingSeatService.changeSeat(bookingFlight.getId(), f.segmentId(),
                passenger.getId(), f.economy.get(0).getId(), null));
    }

    // ---------- fixtures

    private record Fixture(Flight flight, FlightFare fare, List<AircraftSeat> economy, List<AircraftSeat> business) {
        Long segmentId() { return flight.getSegments().getFirst().getId(); }
    }

    private Fixture fixture(int economySeats, int businessSeats) {
        Airline airline = airline();
        Aircraft aircraft = new Aircraft(); aircraft.setAirline(airline); aircraft.setModel("Phase 1 aircraft");
        aircraft.setRegistrationNumber("P" + UUID.randomUUID().toString().replace("-", "").substring(0, 9).toUpperCase());
        aircraft.setTotalSeats(economySeats + businessSeats); aircraft.setStandardSeatPrice(new BigDecimal("8.00"));
        aircraft = aircraftRepository.save(aircraft);
        List<AircraftSeat> business = new ArrayList<>(), economy = new ArrayList<>();
        for (int i = 1; i <= businessSeats; i++) business.add(seatRow(aircraft, "B" + i, CabinClass.BUSINESS));
        for (int i = 1; i <= economySeats; i++) economy.add(seatRow(aircraft, "E" + i, CabinClass.ECONOMY));
        LocalDate day = LocalDate.now().plusDays(20);
        FlightSegment segment = new FlightSegment(); segment.setSequenceNumber(1); segment.setAirline(airline); segment.setAircraft(aircraft);
        segment.setOriginAirport(airport()); segment.setDestinationAirport(airport()); segment.setFlightNumber("PH" + CODES.incrementAndGet());
        segment.setDepartureTime(day.atTime(10, 0)); segment.setArrivalTime(day.atTime(12, 0));
        Flight flight = new Flight(); flight.setSegments(List.of(segment)); flight.setStatus(FlightStatus.SCHEDULED);
        flight = flightService.create(flight);
        FlightFare fare = new FlightFare(); fare.setFareName("Basic"); fare.setPrice(new BigDecimal("100.00")); fare.setCurrency("EUR");
        fare.setPersonalItemIncluded(true); fare.setCabinBagIncluded(false); fare.setCheckedBagsIncluded(0);
        fare.setChangesAllowed(false); fare.setRefundAllowed(false);
        return new Fixture(flight, fareService.create(flight.getId(), fare), economy, business);
    }

    private AircraftSeat seatRow(Aircraft aircraft, String number, CabinClass cabin) {
        AircraftSeat seat = new AircraftSeat(); seat.setAircraft(aircraft); seat.setSeatNumber(number); seat.setCabinClass(cabin);
        return aircraftSeatRepository.save(seat);
    }

    private AircraftSeat special(AircraftSeat seat, SeatCategory category, String surcharge) {
        seat.setSeatCategory(category); seat.setAdditionalPrice(new BigDecimal(surcharge));
        return aircraftSeatRepository.saveAndFlush(seat);
    }

    private Addon priorityAddon(Flight flight, String price) {
        Addon addon = addonRepository.findAll().stream().filter(a -> AddonCodes.PRIORITY_BOARDING.equals(a.getCode())).findFirst()
                .orElseGet(() -> {
                    Addon created = new Addon(); created.setName("Priority boarding " + UUID.randomUUID()); created.setDescription("phase 1");
                    created.setAddonType(AddonType.SERVICE); created.setPrice(new BigDecimal(price)); created.setCurrency("EUR");
                    created.setCode(AddonCodes.PRIORITY_BOARDING);
                    return addonRepository.save(created);
                });
        FlightAddonPrice offer = flightAddonPriceRepository.findByFlight_IdAndAddon_Id(flight.getId(), addon.getId()).orElseGet(FlightAddonPrice::new);
        offer.setFlight(flight); offer.setAddon(addon); offer.setPrice(new BigDecimal(price)); offer.setCurrency("EUR");
        flightAddonPriceRepository.saveAndFlush(offer);
        return addon;
    }

    private static BookingDtos.SeatSelection seat(int passengerIndex, AircraftSeat seat) {
        return new BookingDtos.SeatSelection(passengerIndex, seat.getId());
    }

    private static BookingDtos.ItinerarySelection itinerary(Fixture f, List<BookingDtos.SeatSelection> seats,
                                                            List<BookingDtos.AddonSelection> addons) {
        List<BookingDtos.SegmentSelection> segments = seats.isEmpty() ? List.of()
                : List.of(new BookingDtos.SegmentSelection(f.segmentId(), seats));
        return new BookingDtos.ItinerarySelection(f.flight.getId(), f.fare.getId(), segments, addons);
    }

    private static BookingDtos.CreateRequest request(int passengers, BookingDtos.ItinerarySelection itinerary) {
        List<PassengerDtos.Request> people = new ArrayList<>();
        for (int i = 0; i < passengers; i++) {
            people.add(new PassengerDtos.Request("P" + i, "Phase", LocalDate.now().minusYears(30), null, "RO", "+40712345678"));
        }
        return new BookingDtos.CreateRequest(people, List.of(itinerary));
    }

    private static Passenger passenger(String name) {
        Passenger p = new Passenger(); p.setFirstName(name); p.setLastName("Phase");
        p.setDateOfBirth(LocalDate.now().minusYears(30)); p.setPhoneNumber("+40712345678"); return p;
    }

    private static BigDecimal priceOf(List<BookingSeat> seats, AircraftSeat aircraftSeat) {
        return seats.stream().filter(s -> s.getAircraftSeat().getId().equals(aircraftSeat.getId())).findFirst().orElseThrow().getSeatPrice();
    }

    private static BookingSeatDtos.SeatAvailability seatOnMap(BookingSeatDtos.SeatMapResponse map, AircraftSeat seat) {
        return map.seats().stream().filter(s -> s.aircraftSeatId().equals(seat.getId())).findFirst().orElseThrow();
    }

    private static void assertMoney(String expected, BigDecimal actual) {
        assertNotNull(actual);
        assertEquals(0, new BigDecimal(expected).compareTo(actual), () -> "expected " + expected + " but was " + actual);
    }

    private User customer() {
        User u = new User(); u.setFirstName("Phase"); u.setLastName("Customer");
        u.setEmail("phase1-" + UUID.randomUUID() + "@example.com"); u.setPassword("ValidPassword123!"); u.setRole(UserRole.CUSTOMER);
        return userService.create(u);
    }

    private Airline airline() {
        String suffix = UUID.randomUUID().toString().replace("-", "").substring(0, 7).toUpperCase();
        Airline value = new Airline(); value.setName("Phase airline " + suffix); value.setCode("P" + suffix); value.setCountry("Romania");
        return airlineRepository.save(value);
    }

    private Airport airport() {
        StringBuilder code;
        do {
            int value = CODES.getAndIncrement();
            code = new StringBuilder(3);
            for (int index = 0; index < 3; index++) { code.append((char) ('A' + value % 26)); value /= 26; }
        } while (airportRepository.existsByIataCodeIgnoreCase(code.toString()));
        Airport airport = new Airport(); airport.setName("Phase airport " + code); airport.setIataCode(code.toString());
        airport.setCity("City " + code); airport.setCountry("Romania"); airport.setCountryCode("RO"); airport.setTimezone("UTC");
        return airportRepository.save(airport);
    }
}
