package com.flightplatform.backend.service;

import com.flightplatform.backend.dto.BookingDtos;
import com.flightplatform.backend.dto.PassengerDtos;
import com.flightplatform.backend.entity.*;
import com.flightplatform.backend.exception.BusinessRuleException;
import com.flightplatform.backend.exception.InvalidOperationException;
import com.flightplatform.backend.repository.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

/** Audit 01 (customer) regression tests: C-04, C-05, C-06, C-13, C-15, C-19. Real services on H2. */
@SpringBootTest
@Transactional
class CustomerBookingRulesIntegrationTest {
    private static final AtomicInteger AIRPORT_CODE_COUNTER = new AtomicInteger(9_000);

    @Autowired AirlineRepository airlineRepository;
    @Autowired AircraftRepository aircraftRepository;
    @Autowired AircraftSeatRepository aircraftSeatRepository;
    @Autowired AirportRepository airportRepository;
    @Autowired FlightRepository flightRepository;
    @Autowired FlightSegmentRepository flightSegmentRepository;
    @Autowired FlightFareService fareService;
    @Autowired com.flightplatform.backend.service.FlightService flightService;
    @Autowired UserService userService;
    @Autowired BookingService bookingService;
    @Autowired BookingRepository bookingRepository;
    @Autowired BookingFlightRepository bookingFlightRepository;
    @Autowired PassengerService passengerService;
    @Autowired PassengerRepository passengerRepository;
    @Autowired BookingAddonService bookingAddonService;
    @Autowired AddonRepository addonRepository;
    @Autowired FlightAddonPriceRepository flightAddonPriceRepository;
    @Autowired PaymentService paymentService;

    // ---------- C-04: add-on added after creation uses the per-flight price and requires an offer
    @Test
    void addonAddedAfterCreationUsesPerFlightPriceNotCatalogPrice() {
        Fixture f = fixture(LocalDate.now().plusDays(20), "UTC");
        Addon bag = addon("Bag C04", AddonType.BAGGAGE, "42.00");
        offer(f.flight, bag, "39.48");
        Booking booking = book(f, 1);
        Long bookingFlightId = bookingFlightRepository.findByBooking_Id(booking.getId()).getFirst().getId();
        Long passengerId = passengerRepository.findByBooking_Id(booking.getId()).getFirst().getId();

        BookingAddon line = bookingAddonService.add(bookingFlightId, bag.getId(), passengerId, 1);

        assertEquals(0, new BigDecimal("39.48").compareTo(line.getPriceAtBooking()));
    }

    @Test
    void addonWithoutOfferOnTheFlightIsRejectedAfterCreation() {
        Fixture f = fixture(LocalDate.now().plusDays(20), "UTC");
        Addon notOffered = addon("Not offered C04", AddonType.SERVICE, "8.00");
        Booking booking = book(f, 1);
        Long bookingFlightId = bookingFlightRepository.findByBooking_Id(booking.getId()).getFirst().getId();
        Long passengerId = passengerRepository.findByBooking_Id(booking.getId()).getFirst().getId();

        assertThrows(BusinessRuleException.class, () -> bookingAddonService.add(bookingFlightId, notOffered.getId(), passengerId, 1));
    }

    // ---------- C-05: the nine-passenger cap also applies to POST /bookings/{id}/passengers
    @Test
    void tenthPassengerCannotBeAddedToAnExistingBooking() {
        Fixture f = fixture(LocalDate.now().plusDays(20), "UTC");
        Booking booking = book(f, 9);

        assertThrows(BusinessRuleException.class, () -> passengerService.create(booking.getId(), passenger("Tenth")));
        assertEquals(9, passengerRepository.countByBooking_Id(booking.getId()));
    }

    // ---------- C-06: round trips must be a real return journey
    @Test
    void returnItineraryDepartingBeforeOutboundArrivalIsRejected() {
        Airline airline = airline(); Aircraft aircraft = aircraft(airline, 4);
        Airport a = airport("UTC"), b = airport("UTC");
        LocalDate day = LocalDate.now().plusDays(30);
        Flight outbound = direct(airline, aircraft, a, b, day.atTime(10, 0), day.atTime(12, 0));
        Flight earlyReturn = direct(airline, aircraft, b, a, day.minusDays(5).atTime(10, 0), day.minusDays(5).atTime(12, 0));
        FlightFare outFare = fare(outbound), retFare = fare(earlyReturn);

        assertThrows(BusinessRuleException.class, () -> bookingService.createBooking(customer().getId(),
                request(1, itinerary(outbound, outFare, 1, 0), itinerary(earlyReturn, retFare, 1, 0))));
    }

    @Test
    void returnItineraryOnAnUnrelatedRouteIsRejected() {
        Airline airline = airline(); Aircraft aircraft = aircraft(airline, 4);
        Airport a = airport("UTC"), b = airport("UTC"), c = airport("UTC"), d = airport("UTC");
        LocalDate day = LocalDate.now().plusDays(30);
        Flight outbound = direct(airline, aircraft, a, b, day.atTime(10, 0), day.atTime(12, 0));
        Flight unrelated = direct(airline, aircraft, c, d, day.plusDays(3).atTime(10, 0), day.plusDays(3).atTime(12, 0));

        assertThrows(BusinessRuleException.class, () -> bookingService.createBooking(customer().getId(),
                request(1, itinerary(outbound, fare(outbound), 1, 0), itinerary(unrelated, fare(unrelated), 1, 0))));
    }

    @Test
    void validReturnJourneyIsAccepted() {
        Airline airline = airline(); Aircraft aircraft = aircraft(airline, 4);
        Airport a = airport("UTC"), b = airport("UTC");
        LocalDate day = LocalDate.now().plusDays(30);
        Flight outbound = direct(airline, aircraft, a, b, day.atTime(10, 0), day.atTime(12, 0));
        Flight back = direct(airline, aircraft, b, a, day.plusDays(4).atTime(10, 0), day.plusDays(4).atTime(12, 0));

        Booking booking = bookingService.createBooking(customer().getId(),
                request(1, itinerary(outbound, fare(outbound), 1, 0), itinerary(back, fare(back), 1, 0)));

        assertEquals(BookingStatus.PENDING, booking.getStatus());
    }

    // ---------- C-13: add-ons are per passenger, with bounded quantities
    @Test
    void addonWithoutPassengerIsRejectedAtCreation() {
        Fixture f = fixture(LocalDate.now().plusDays(20), "UTC");
        Addon meal = addon("Meal C13", AddonType.SERVICE, "12.00"); offer(f.flight, meal, "12.00");

        assertThrows(BusinessRuleException.class, () -> bookingService.createBooking(customer().getId(),
                request(1, itineraryWithAddons(f, 1, List.of(new BookingDtos.AddonSelection(meal.getId(), null, 1))))));
    }

    @Test
    void serviceAddonQuantityAboveOneIsRejected() {
        Fixture f = fixture(LocalDate.now().plusDays(20), "UTC");
        Addon meal = addon("Meal qty C13", AddonType.SERVICE, "12.00"); offer(f.flight, meal, "12.00");

        assertThrows(BusinessRuleException.class, () -> bookingService.createBooking(customer().getId(),
                request(1, itineraryWithAddons(f, 1, List.of(new BookingDtos.AddonSelection(meal.getId(), 0, 500))))));
    }

    @Test
    void baggageQuantityAboveThreeIsRejectedAfterCreation() {
        Fixture f = fixture(LocalDate.now().plusDays(20), "UTC");
        Addon bag = addon("Bag qty C13", AddonType.BAGGAGE, "25.00"); offer(f.flight, bag, "25.00");
        Booking booking = book(f, 1);
        Long bookingFlightId = bookingFlightRepository.findByBooking_Id(booking.getId()).getFirst().getId();
        Long passengerId = passengerRepository.findByBooking_Id(booking.getId()).getFirst().getId();

        assertThrows(BusinessRuleException.class, () -> bookingAddonService.add(bookingFlightId, bag.getId(), passengerId, 4));
        assertThrows(BusinessRuleException.class, () -> bookingAddonService.add(bookingFlightId, bag.getId(), null, 1));
    }

    @Test
    void servicesArePricedPerPassenger() {
        Fixture f = fixture(LocalDate.now().plusDays(20), "UTC");
        Addon meal = addon("Meal price C13", AddonType.SERVICE, "12.00"); offer(f.flight, meal, "12.00");

        Booking booking = bookingService.createBooking(customer().getId(), request(2, itineraryWithAddons(f, 2, List.of(
                new BookingDtos.AddonSelection(meal.getId(), 0, 1), new BookingDtos.AddonSelection(meal.getId(), 1, 1)))));

        // 2 x 100.00 fare + 2 x 12.00 meal + 2 x 8.00 standard seat (check-in phase 1: every seat has a price)
        assertEquals(0, new BigDecimal("240.00").compareTo(booking.getTotalPrice()));
    }

    // ---------- C-15: payment uses the airport clock, like booking creation
    @Test
    void paymentIsRejectedWhenTheFlightHasAlreadyDepartedInAirportTime() {
        String zone = "Pacific/Kiritimati"; // UTC+14: far ahead of any server clock
        Fixture f = fixture(LocalDate.now(ZoneId.of(zone)).plusDays(2), zone);
        Booking booking = book(f, 1);
        // Move the itinerary so that it departed one hour ago in the origin airport's local time.
        LocalDateTime departedLocal = LocalDateTime.now(ZoneId.of(zone)).minusHours(1);
        FlightSegment segment = f.flight.getSegments().getFirst();
        segment.setDepartureTime(departedLocal); segment.setArrivalTime(departedLocal.plusHours(2));
        f.flight.setDepartureTime(departedLocal); f.flight.setArrivalTime(departedLocal.plusHours(2));
        flightSegmentRepository.saveAndFlush(segment); flightRepository.saveAndFlush(f.flight);

        assertThrows(InvalidOperationException.class, () -> paymentService.createPayment(booking.getId(), PaymentMethod.CARD));
    }

    // ---------- C-19: an expired hold cannot be edited even before it is marked EXPIRED
    @Test
    void expiredPendingBookingRejectsPassengerAndAddonChanges() {
        Fixture f = fixture(LocalDate.now().plusDays(20), "UTC");
        Addon bag = addon("Bag C19", AddonType.BAGGAGE, "25.00"); offer(f.flight, bag, "25.00");
        Booking booking = book(f, 1);
        booking.setExpiresAt(LocalDateTime.now().minusMinutes(1)); bookingRepository.saveAndFlush(booking);
        Long bookingFlightId = bookingFlightRepository.findByBooking_Id(booking.getId()).getFirst().getId();
        Long passengerId = passengerRepository.findByBooking_Id(booking.getId()).getFirst().getId();

        assertThrows(InvalidOperationException.class, () -> passengerService.create(booking.getId(), passenger("Late")));
        assertThrows(InvalidOperationException.class, () -> bookingAddonService.add(bookingFlightId, bag.getId(), passengerId, 1));
    }

    // ---------- fixtures
    private record Fixture(Flight flight, FlightFare fare, List<AircraftSeat> seats) { }

    private Fixture fixture(LocalDate day, String timezone) {
        Airline airline = airline(); Aircraft aircraft = aircraft(airline, 12);
        Flight flight = direct(airline, aircraft, airport(timezone), airport(timezone), day.atTime(10, 0), day.atTime(12, 0));
        return new Fixture(flight, fare(flight), aircraftSeatRepository.findByAircraft_Id(aircraft.getId()));
    }

    private Booking book(Fixture f, int passengers) {
        return bookingService.createBooking(customer().getId(), request(passengers, itineraryWithAddons(f, passengers, List.of())));
    }

    private BookingDtos.CreateRequest request(int passengers, BookingDtos.ItinerarySelection... itineraries) {
        List<PassengerDtos.Request> people = new ArrayList<>();
        for (int i = 0; i < passengers; i++) people.add(passengerRequest("P" + i));
        return new BookingDtos.CreateRequest(people, List.of(itineraries));
    }

    private BookingDtos.ItinerarySelection itineraryWithAddons(Fixture f, int passengers, List<BookingDtos.AddonSelection> addons) {
        List<BookingDtos.SeatSelection> seats = new ArrayList<>();
        for (int i = 0; i < passengers; i++) seats.add(new BookingDtos.SeatSelection(i, f.seats.get(i).getId()));
        return new BookingDtos.ItinerarySelection(f.flight.getId(), f.fare.getId(),
                List.of(new BookingDtos.SegmentSelection(f.flight.getSegments().getFirst().getId(), seats)), addons);
    }

    private BookingDtos.ItinerarySelection itinerary(Flight flight, FlightFare fare, int passengers, int firstSeat) {
        List<AircraftSeat> seats = aircraftSeatRepository.findByAircraft_Id(flight.getSegments().getFirst().getAircraft().getId());
        List<BookingDtos.SeatSelection> picks = new ArrayList<>();
        for (int i = 0; i < passengers; i++) picks.add(new BookingDtos.SeatSelection(i, seats.get(firstSeat + i).getId()));
        return new BookingDtos.ItinerarySelection(flight.getId(), fare.getId(),
                List.of(new BookingDtos.SegmentSelection(flight.getSegments().getFirst().getId(), picks)), List.of());
    }

    private static PassengerDtos.Request passengerRequest(String name) {
        return new PassengerDtos.Request(name, "Tester", LocalDate.now().minusYears(30), null, "RO", "+40712345678");
    }

    private static Passenger passenger(String name) {
        Passenger p = new Passenger(); p.setFirstName(name); p.setLastName("Tester");
        p.setDateOfBirth(LocalDate.now().minusYears(30)); p.setPhoneNumber("+40712345678"); return p;
    }

    private User customer() {
        User u = new User(); u.setFirstName("Rules"); u.setLastName("Customer");
        u.setEmail("rules-" + UUID.randomUUID() + "@example.com"); u.setPassword("ValidPassword123!"); u.setRole(UserRole.CUSTOMER);
        return userService.create(u);
    }

    private Addon addon(String name, AddonType type, String catalogPrice) {
        Addon a = new Addon(); a.setName(name + " " + UUID.randomUUID()); a.setDescription("audit");
        a.setAddonType(type); a.setPrice(new BigDecimal(catalogPrice)); a.setCurrency("EUR");
        return addonRepository.save(a);
    }

    private void offer(Flight flight, Addon addon, String price) {
        flightAddonPriceRepository.findByFlight_IdAndAddon_Id(flight.getId(), addon.getId()).ifPresent(flightAddonPriceRepository::delete);
        FlightAddonPrice o = new FlightAddonPrice(); o.setFlight(flight); o.setAddon(addon);
        o.setPrice(new BigDecimal(price)); o.setCurrency("EUR"); flightAddonPriceRepository.saveAndFlush(o);
    }

    private Airline airline() {
        String suffix = UUID.randomUUID().toString().replace("-", "").substring(0, 7).toUpperCase();
        Airline value = new Airline(); value.setName("Rules airline " + suffix); value.setCode("R" + suffix); value.setCountry("Romania");
        return airlineRepository.save(value);
    }

    private Aircraft aircraft(Airline airline, int seatCount) {
        Aircraft value = new Aircraft(); value.setAirline(airline); value.setModel("Rules aircraft");
        value.setRegistrationNumber("Q" + UUID.randomUUID().toString().replace("-", "").substring(0, 9).toUpperCase()); value.setTotalSeats(seatCount);
        value = aircraftRepository.save(value);
        for (int i = 1; i <= seatCount; i++) {
            AircraftSeat seat = new AircraftSeat(); seat.setAircraft(value); seat.setSeatNumber("R" + i); seat.setCabinClass(CabinClass.ECONOMY);
            aircraftSeatRepository.save(seat);
        }
        return value;
    }

    private Airport airport(String timezone) {
        StringBuilder code;
        do { // other test classes commit airports with random codes; never reuse one
            int value = AIRPORT_CODE_COUNTER.getAndIncrement();
            code = new StringBuilder(3);
        for (int index = 0; index < 3; index++) { code.append((char) ('A' + value % 26)); value /= 26; }
        } while (airportRepository.existsByIataCodeIgnoreCase(code.toString()));
        Airport airport = new Airport(); airport.setName("Rules airport " + code); airport.setIataCode(code.toString());
        airport.setCity("City " + code); airport.setCountry("Romania"); airport.setTimezone(timezone);
        return airportRepository.save(airport);
    }

    private Flight direct(Airline airline, Aircraft aircraft, Airport origin, Airport destination,
                          LocalDateTime departure, LocalDateTime arrival) {
        FlightSegment segment = new FlightSegment(); segment.setSequenceNumber(1); segment.setAirline(airline); segment.setAircraft(aircraft);
        segment.setOriginAirport(origin); segment.setDestinationAirport(destination); segment.setFlightNumber("RL" + AIRPORT_CODE_COUNTER.incrementAndGet());
        segment.setDepartureTime(departure); segment.setArrivalTime(arrival);
        Flight flight = new Flight(); flight.setSegments(List.of(segment)); flight.setStatus(FlightStatus.SCHEDULED);
        return flightService.create(flight);
    }

    private FlightFare fare(Flight flight) {
        FlightFare fare = new FlightFare(); fare.setFareName("Basic"); fare.setPrice(new BigDecimal("100.00")); fare.setCurrency("EUR");
        fare.setPersonalItemIncluded(true); fare.setCabinBagIncluded(false); fare.setCheckedBagsIncluded(0);
        fare.setChangesAllowed(false); fare.setRefundAllowed(false);
        return fareService.create(flight.getId(), fare);
    }
}
