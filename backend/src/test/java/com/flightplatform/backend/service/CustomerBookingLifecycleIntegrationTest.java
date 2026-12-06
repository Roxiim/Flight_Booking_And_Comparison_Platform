package com.flightplatform.backend.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.flightplatform.backend.dto.BookingDtos;
import com.flightplatform.backend.dto.PassengerDtos;
import com.flightplatform.backend.entity.*;
import com.flightplatform.backend.exception.InvalidOperationException;
import com.flightplatform.backend.repository.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Audit 01 (customer), group 2: T-D9, C-02/T-D8, T-D6/C-07, T-D7. Real services, real security filter, H2. */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class CustomerBookingLifecycleIntegrationTest {
    private static final String PASSWORD = "ValidPassword123!";
    private static final AtomicInteger CODES = new AtomicInteger(12_000);

    @Autowired MockMvc mvc;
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
    @Autowired BookingSeatRepository bookingSeatRepository;
    @Autowired BookingSeatService bookingSeatService;
    @Autowired PassengerRepository passengerRepository;
    @Autowired PaymentService paymentService;
    @Autowired PaymentRepository paymentRepository;
    private final ObjectMapper json = new ObjectMapper();

    // ---------- T-D9: platform admin has read-only access to customer resources
    @Test
    void platformAdminCanReadButNotModifyACustomerBooking() throws Exception {
        Trip trip = trip(48, false);
        User owner = user(UserRole.CUSTOMER);
        Booking booking = book(owner, trip);
        Long bookingFlightId = bookingFlightRepository.findByBooking_Id(booking.getId()).getFirst().getId();
        Long passengerId = passengerRepository.findByBooking_Id(booking.getId()).getFirst().getId();
        Long segmentId = trip.flight.getSegments().getFirst().getId();
        String admin = login(user(UserRole.PLATFORM_ADMIN));

        mvc.perform(get("/api/v1/bookings/{id}", booking.getId()).header("Authorization", admin)).andExpect(status().isOk());
        mvc.perform(get("/api/v1/bookings/{id}/payments", booking.getId()).header("Authorization", admin)).andExpect(status().isOk());
        mvc.perform(get("/api/v1/bookings/{id}/passengers", booking.getId()).header("Authorization", admin)).andExpect(status().isOk());
        mvc.perform(get("/api/v1/booking-flights/{id}/seats", bookingFlightId).header("Authorization", admin)).andExpect(status().isOk());

        mvc.perform(post("/api/v1/bookings/{id}/payments", booking.getId()).header("Authorization", admin)
                .contentType(MediaType.APPLICATION_JSON).content("{\"paymentMethod\":\"CARD\"}")).andExpect(status().isForbidden());
        mvc.perform(post("/api/v1/bookings/{id}/cancel", booking.getId()).header("Authorization", admin)).andExpect(status().isForbidden());
        mvc.perform(post("/api/v1/bookings/{id}/recalculate-total", booking.getId()).header("Authorization", admin)).andExpect(status().isForbidden());
        mvc.perform(post("/api/v1/bookings/{id}/passengers", booking.getId()).header("Authorization", admin)
                .contentType(MediaType.APPLICATION_JSON).content(passengerJson())).andExpect(status().isForbidden());
        mvc.perform(put("/api/v1/booking-flights/{id}/segments/{sid}/seats", bookingFlightId, segmentId).header("Authorization", admin)
                .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(Map.of("passengerId", passengerId, "aircraftSeatId", trip.seats.get(5).getId()))))
                .andExpect(status().isForbidden());
        mvc.perform(post("/api/v1/booking-flights/{id}/addons", bookingFlightId).header("Authorization", admin)
                .contentType(MediaType.APPLICATION_JSON).content("{\"addonId\":1,\"passengerId\":" + passengerId + ",\"quantity\":1}"))
                .andExpect(status().isForbidden());
        assertEquals(BookingStatus.PENDING, bookingRepository.findById(booking.getId()).orElseThrow().getStatus());

        // The owner can still pay.
        mvc.perform(post("/api/v1/bookings/{id}/payments", booking.getId()).header("Authorization", login(owner))
                .contentType(MediaType.APPLICATION_JSON).content("{\"paymentMethod\":\"CARD\"}")).andExpect(status().isCreated());
    }

    @Test
    void platformAdminCannotSimulateACustomerPayment() throws Exception {
        Trip trip = trip(48, false);
        User owner = user(UserRole.CUSTOMER);
        Booking booking = book(owner, trip);
        Payment payment = paymentService.createPayment(booking.getId(), PaymentMethod.CARD);

        mvc.perform(post("/api/v1/payments/{id}/simulate", payment.getId()).header("Authorization", login(user(UserRole.PLATFORM_ADMIN)))
                .contentType(MediaType.APPLICATION_JSON).content("{\"successful\":true}")).andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/payments/{id}", payment.getId()).header("Authorization", login(user(UserRole.PLATFORM_ADMIN))))
                .andExpect(status().isOk());
    }

    // ---------- C-02 + T-D8: refundable fare AND more than 24h (configurable) before the first departure
    @Test
    void refundableConfirmedBookingCannotBeCancelledWithinTheDeadline() {
        Trip trip = trip(10, true);
        Booking booking = paid(book(user(UserRole.CUSTOMER), trip));

        assertThrows(InvalidOperationException.class, () -> bookingService.cancel(booking.getId()));
        assertEquals(BookingStatus.CONFIRMED, bookingRepository.findById(booking.getId()).orElseThrow().getStatus());
    }

    @Test
    void refundableConfirmedBookingCannotBeCancelledAfterDeparture() {
        Trip trip = trip(72, true);
        Booking booking = paid(book(user(UserRole.CUSTOMER), trip));
        moveDeparture(trip.flight, LocalDateTime.now(ZoneOffset.UTC).minusDays(2));

        assertThrows(InvalidOperationException.class, () -> bookingService.cancel(booking.getId()));
        assertEquals(PaymentStatus.COMPLETED, paymentRepository.findByBooking_Id(booking.getId()).getFirst().getStatus());
    }

    @Test
    void refundableConfirmedBookingIsCancelledAndRefundedBeforeTheDeadline() {
        Trip trip = trip(72, true);
        Booking booking = paid(book(user(UserRole.CUSTOMER), trip));

        bookingService.cancel(booking.getId());

        assertEquals(BookingStatus.CANCELLED, bookingRepository.findById(booking.getId()).orElseThrow().getStatus());
        assertEquals(PaymentStatus.REFUNDED, paymentRepository.findByBooking_Id(booking.getId()).getFirst().getStatus());
    }

    @Test
    void bookingSummaryExposesCancellableWithAReason() throws Exception {
        User owner = user(UserRole.CUSTOMER);
        Booking nonRefundable = paid(book(owner, trip(72, false)));
        Booking tooLate = paid(book(owner, trip(10, true)));
        Booking pending = book(owner, trip(72, false));
        String token = login(owner);

        mvc.perform(get("/api/v1/bookings").header("Authorization", token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.id == %d)].cancellable".formatted(nonRefundable.getId())).value(false))
                .andExpect(jsonPath("$[?(@.id == %d)].cancellationBlockedReason".formatted(nonRefundable.getId())).value("NON_REFUNDABLE_FARE"))
                .andExpect(jsonPath("$[?(@.id == %d)].cancellable".formatted(tooLate.getId())).value(false))
                .andExpect(jsonPath("$[?(@.id == %d)].cancellationBlockedReason".formatted(tooLate.getId())).value("DEADLINE_PASSED"))
                .andExpect(jsonPath("$[?(@.id == %d)].cancellable".formatted(pending.getId())).value(true));
        mvc.perform(get("/api/v1/bookings/{id}", nonRefundable.getId()).header("Authorization", token))
                .andExpect(jsonPath("$.booking.cancellable").value(false));
    }

    // ---------- T-D6: scheduled expiration job
    @Test
    void expirationJobExpiresOverdueHoldsReleasesSeatsAndFailsPendingPayments() {
        Trip trip = trip(48, false);
        Booking booking = book(user(UserRole.CUSTOMER), trip);
        Payment payment = paymentService.createPayment(booking.getId(), PaymentMethod.CARD);
        booking.setExpiresAt(LocalDateTime.now().minusMinutes(1)); bookingRepository.saveAndFlush(booking);

        int expired = bookingService.expireOverdueReservations();

        assertTrue(expired >= 1);
        assertEquals(BookingStatus.EXPIRED, bookingRepository.findById(booking.getId()).orElseThrow().getStatus());
        assertEquals(0, bookingSeatRepository.findByBookingFlight_Booking_Id(booking.getId()).size());
        assertEquals(PaymentStatus.FAILED, paymentRepository.findById(payment.getId()).orElseThrow().getStatus());
    }

    @Test
    void expirationJobIsScheduled() throws Exception {
        Scheduled scheduled = BookingExpirationJob.class.getMethod("expireOverdueReservations").getAnnotation(Scheduled.class);
        assertNotNull(scheduled, "BookingExpirationJob.expireOverdueReservations must be @Scheduled");
    }

    // ---------- C-07: the public seat map is read-only and treats expired holds as free
    @Test
    void seatMapDoesNotChangeDataAndShowsExpiredHoldsAsAvailable() {
        Trip trip = trip(48, false);
        Booking booking = book(user(UserRole.CUSTOMER), trip);
        booking.setExpiresAt(LocalDateTime.now().minusMinutes(1)); bookingRepository.saveAndFlush(booking);
        Long heldSeatId = trip.seats.getFirst().getId();
        Long segmentId = trip.flight.getSegments().getFirst().getId();

        var map = bookingSeatService.getSeatMap(trip.flight.getId(), segmentId);

        assertTrue(map.seats().stream().filter(s -> s.aircraftSeatId().equals(heldSeatId)).findFirst().orElseThrow().available());
        assertEquals(BookingStatus.PENDING, bookingRepository.findById(booking.getId()).orElseThrow().getStatus(),
                "GET seat map must not expire bookings (that is the job's responsibility)");
        assertEquals(1, bookingSeatRepository.findByBookingFlight_Booking_Id(booking.getId()).size());
    }

    // ---------- T-D7: cancelling a flight cancels and refunds its bookings atomically
    @Test
    void cancellingAFlightCancelsItsBookingsRefundsPaymentsAndReleasesSeats() {
        Trip trip = trip(72, false);
        Booking confirmed = paid(book(user(UserRole.CUSTOMER), trip));
        Booking pending = book(user(UserRole.CUSTOMER), trip, 1);
        Payment pendingPayment = paymentService.createPayment(pending.getId(), PaymentMethod.CARD);

        flightService.cancel(trip.flight.getId());

        assertEquals(BookingStatus.CANCELLED, bookingRepository.findById(confirmed.getId()).orElseThrow().getStatus());
        assertEquals(PaymentStatus.REFUNDED, paymentRepository.findByBooking_Id(confirmed.getId()).getFirst().getStatus());
        assertEquals(BookingStatus.CANCELLED, bookingRepository.findById(pending.getId()).orElseThrow().getStatus());
        assertEquals(PaymentStatus.FAILED, paymentRepository.findById(pendingPayment.getId()).orElseThrow().getStatus());
        assertEquals(0, bookingSeatRepository.findByBookingFlight_Booking_Id(confirmed.getId()).size());
        assertEquals(0, bookingSeatRepository.findByBookingFlight_Booking_Id(pending.getId()).size());
    }

    // ---------- fixtures
    private record Trip(Flight flight, FlightFare fare, List<AircraftSeat> seats) { }

    /** A direct flight in a UTC airport departing {@code hoursAhead} hours from now. */
    private Trip trip(int hoursAhead, boolean refundable) {
        Airline airline = new Airline(); String sfx = UUID.randomUUID().toString().replace("-", "").substring(0, 7).toUpperCase();
        airline.setName("Lifecycle " + sfx); airline.setCode("L" + sfx); airline.setCountry("Romania"); airline = airlineRepository.save(airline);
        Aircraft aircraft = new Aircraft(); aircraft.setAirline(airline); aircraft.setModel("Lifecycle aircraft");
        aircraft.setRegistrationNumber("L" + UUID.randomUUID().toString().replace("-", "").substring(0, 9).toUpperCase()); aircraft.setTotalSeats(8);
        aircraft = aircraftRepository.save(aircraft);
        for (int i = 1; i <= 8; i++) {
            AircraftSeat seat = new AircraftSeat(); seat.setAircraft(aircraft); seat.setSeatNumber("L" + i); seat.setCabinClass(CabinClass.ECONOMY);
            aircraftSeatRepository.save(seat);
        }
        LocalDateTime departure = LocalDateTime.now(ZoneOffset.UTC).plusHours(hoursAhead).withSecond(0).withNano(0);
        FlightSegment segment = new FlightSegment(); segment.setSequenceNumber(1); segment.setAirline(airline); segment.setAircraft(aircraft);
        segment.setOriginAirport(airport()); segment.setDestinationAirport(airport()); segment.setFlightNumber("LC" + CODES.incrementAndGet());
        segment.setDepartureTime(departure); segment.setArrivalTime(departure.plusHours(2));
        Flight flight = new Flight(); flight.setSegments(List.of(segment)); flight.setStatus(FlightStatus.SCHEDULED);
        flight = flightService.create(flight);
        FlightFare fare = new FlightFare(); fare.setFareName(refundable ? "Flex" : "Basic"); fare.setPrice(new BigDecimal("100.00")); fare.setCurrency("EUR");
        fare.setPersonalItemIncluded(true); fare.setCabinBagIncluded(false); fare.setCheckedBagsIncluded(0);
        fare.setChangesAllowed(false); fare.setRefundAllowed(refundable);
        fare = fareService.create(flight.getId(), fare);
        return new Trip(flight, fare, aircraftSeatRepository.findByAircraft_Id(aircraft.getId()));
    }

    private Booking book(User owner, Trip trip) { return book(owner, trip, 0); }

    private Booking book(User owner, Trip trip, int seatIndex) {
        var itinerary = new BookingDtos.ItinerarySelection(trip.flight.getId(), trip.fare.getId(),
                List.of(new BookingDtos.SegmentSelection(trip.flight.getSegments().getFirst().getId(),
                        List.of(new BookingDtos.SeatSelection(0, trip.seats.get(seatIndex).getId())))), List.of());
        return bookingService.createBooking(owner.getId(), new BookingDtos.CreateRequest(
                List.of(new PassengerDtos.Request("Life", "Cycle", java.time.LocalDate.now().minusYears(30), null, "RO", "+40712345678")),
                List.of(itinerary)));
    }

    private Booking paid(Booking booking) {
        Payment payment = paymentService.createPayment(booking.getId(), PaymentMethod.CARD);
        paymentService.processSimulatedPayment(payment.getId(), true);
        return bookingRepository.findById(booking.getId()).orElseThrow();
    }

    private void moveDeparture(Flight flight, LocalDateTime departure) {
        FlightSegment segment = flight.getSegments().getFirst();
        segment.setDepartureTime(departure); segment.setArrivalTime(departure.plusHours(2));
        flight.setDepartureTime(departure); flight.setArrivalTime(departure.plusHours(2));
        flightSegmentRepository.saveAndFlush(segment); flightRepository.saveAndFlush(flight);
    }

    private Airport airport() {
        StringBuilder code;
        do { // other test classes commit airports with random codes; never reuse one
            int value = CODES.getAndIncrement();
            code = new StringBuilder(3);
        for (int i = 0; i < 3; i++) { code.append((char) ('A' + value % 26)); value /= 26; }
        } while (airportRepository.existsByIataCodeIgnoreCase(code.toString()));
        Airport airport = new Airport(); airport.setName("Lifecycle " + code); airport.setIataCode(code.toString());
        airport.setCity("City " + code); airport.setCountry("Romania"); airport.setTimezone("UTC");
        return airportRepository.save(airport);
    }

    private User user(UserRole role) {
        User u = new User(); u.setFirstName("Life"); u.setLastName(role.name());
        u.setEmail("life-" + UUID.randomUUID() + "@example.com"); u.setPassword(PASSWORD); u.setRole(role);
        return userService.create(u);
    }

    private String login(User user) throws Exception {
        String body = mvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("email", user.getEmail(), "password", PASSWORD))))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return "Bearer " + json.readTree(body).get("accessToken").asText();
    }

    private static String passengerJson() {
        return "{\"firstName\":\"Extra\",\"lastName\":\"Person\",\"dateOfBirth\":\"1990-01-01\",\"phoneNumber\":\"+40712345678\"}";
    }
}
