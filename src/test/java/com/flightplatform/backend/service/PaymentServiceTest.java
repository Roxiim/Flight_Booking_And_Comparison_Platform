package com.flightplatform.backend.service;

import com.flightplatform.backend.entity.*;
import com.flightplatform.backend.exception.InvalidOperationException;
import com.flightplatform.backend.repository.BookingRepository;
import com.flightplatform.backend.repository.BookingFlightRepository;
import com.flightplatform.backend.repository.PassengerRepository;
import com.flightplatform.backend.repository.PaymentRepository;
import com.flightplatform.backend.repository.BookingSeatRepository;
import com.flightplatform.backend.repository.FlightSegmentRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class PaymentServiceTest {
    @Mock PaymentRepository payments;
    @Mock BookingRepository bookings;
    @Mock BookingFlightRepository bookingFlights;
    @Mock PassengerRepository passengers;
    @Mock BookingSeatRepository seats;
    @Mock FlightSegmentRepository flightSegments;
    @Mock BookingService bookingService;
    @InjectMocks PaymentService service;

    @Test void createsPendingPaymentForBookingTotal() {
        Fixture f = fixture(); readyForPayment(f);
        when(bookings.findByIdForUpdate(6L)).thenReturn(Optional.of(f.booking));
        when(bookingFlights.countByBooking_Id(6L)).thenReturn(1L);
        when(payments.existsByBooking_IdAndStatus(6L, PaymentStatus.PENDING)).thenReturn(false);
        when(payments.existsByBooking_IdAndStatus(6L, PaymentStatus.COMPLETED)).thenReturn(false);
        when(bookingService.recalculateTotal(6L)).thenReturn(f.booking);
        when(payments.save(any(Payment.class))).thenAnswer(invocation -> invocation.getArgument(0));

        Payment result = service.createPayment(6L, PaymentMethod.CARD);

        assertEquals(new BigDecimal("88.25"), result.getAmount());
        assertEquals(PaymentStatus.PENDING, result.getStatus());
        assertTrue(result.getTransactionReference().startsWith("SIM-"));
    }

    @Test void successfulSimulationConfirmsBooking() {
        Fixture f = fixture(); readyForPayment(f);
        Payment payment = pendingPayment(f.booking);
        when(payments.findByIdForUpdate(9L)).thenReturn(Optional.of(payment));
        when(bookings.findByIdForUpdate(6L)).thenReturn(Optional.of(f.booking));
        when(payments.existsByBooking_IdAndStatus(6L, PaymentStatus.COMPLETED)).thenReturn(false);
        when(payments.save(payment)).thenReturn(payment);
        when(bookings.save(f.booking)).thenReturn(f.booking);

        assertEquals(PaymentStatus.COMPLETED, service.processSimulatedPayment(9L, true).getStatus());
        assertEquals(BookingStatus.CONFIRMED, f.booking.getStatus());
        assertNotNull(payment.getPaymentDate());
    }

    @Test void failedSimulationCancelsBookingAndReleasesSeats() {
        Fixture f = fixture();
        Payment payment = pendingPayment(f.booking);
        when(payments.findByIdForUpdate(9L)).thenReturn(Optional.of(payment));
        when(bookings.findByIdForUpdate(6L)).thenReturn(Optional.of(f.booking));
        when(payments.save(payment)).thenReturn(payment);
        when(bookings.save(f.booking)).thenReturn(f.booking);

        assertEquals(PaymentStatus.FAILED, service.processSimulatedPayment(9L, false).getStatus());
        assertEquals(BookingStatus.CANCELLED, f.booking.getStatus());
        verify(seats).deleteByBookingFlight_Booking_Id(6L);
    }

    @Test void rejectsSecondPendingPayment() {
        Fixture f = fixture(); readyForPayment(f);
        when(bookings.findByIdForUpdate(6L)).thenReturn(Optional.of(f.booking));
        when(bookingFlights.countByBooking_Id(6L)).thenReturn(1L);
        when(payments.existsByBooking_IdAndStatus(6L, PaymentStatus.PENDING)).thenReturn(true);
        assertThrows(InvalidOperationException.class,
                () -> service.createPayment(6L, PaymentMethod.PAYPAL));
        verify(payments, never()).save(any());
    }

    @Test void requiresPassengerAndFlightBeforePayment() {
        when(bookings.findByIdForUpdate(6L)).thenReturn(Optional.of(booking()));
        when(bookingFlights.findByBooking_Id(6L)).thenReturn(List.of());
        when(passengers.countByBooking_Id(6L)).thenReturn(0L);
        assertThrows(com.flightplatform.backend.exception.BusinessRuleException.class,
                () -> service.createPayment(6L, PaymentMethod.CARD));
        verify(payments, never()).save(any());
    }

    @Test void rejectsPaymentAfterReservationExpiry() {
        Booking booking = booking(); booking.setExpiresAt(LocalDateTime.now().minusSeconds(1));
        when(bookings.findByIdForUpdate(6L)).thenReturn(Optional.of(booking));
        assertThrows(InvalidOperationException.class, () -> service.createPayment(6L, PaymentMethod.CARD));
        verify(payments, never()).save(any());
    }

    private void readyForPayment(Fixture f) {
        when(bookingFlights.findByBooking_Id(6L)).thenReturn(List.of(f.bookingFlight));
        when(passengers.countByBooking_Id(6L)).thenReturn(1L);
        when(flightSegments.findByFlight_IdOrderBySequenceNumberAsc(20L)).thenReturn(List.of(f.segment));
        when(seats.findByBookingFlight_Id(30L)).thenReturn(List.of(f.bookingSeat));
    }

    private static Fixture fixture() {
        Booking booking = booking();
        Flight flight = new Flight(); flight.setId(20L); flight.setStatus(FlightStatus.SCHEDULED);
        flight.setItineraryComplete(true); flight.setDepartureTime(LocalDateTime.now().plusDays(4));
        BookingFlight bookingFlight = new BookingFlight(); bookingFlight.setId(30L);
        bookingFlight.setBooking(booking); bookingFlight.setFlight(flight);
        FlightSegment segment = new FlightSegment(); segment.setId(40L); segment.setFlight(flight);
        Passenger passenger = new Passenger(); passenger.setId(50L); passenger.setBooking(booking);
        AircraftSeat aircraftSeat = new AircraftSeat(); aircraftSeat.setId(60L);
        BookingSeat seat = new BookingSeat(); seat.setId(70L); seat.setBookingFlight(bookingFlight);
        seat.setFlightSegment(segment); seat.setPassenger(passenger); seat.setAircraftSeat(aircraftSeat);
        return new Fixture(booking, bookingFlight, segment, seat);
    }

    private static Booking booking() {
        Booking booking = new Booking(); booking.setId(6L); booking.setStatus(BookingStatus.PENDING);
        booking.setTotalPrice(new BigDecimal("88.25")); booking.setCurrency("EUR");
        booking.setExpiresAt(LocalDateTime.now().plusMinutes(15)); return booking;
    }

    private static Payment pendingPayment(Booking booking) {
        Payment payment = new Payment(); payment.setId(9L); payment.setBooking(booking); payment.setStatus(PaymentStatus.PENDING); return payment;
    }

    private record Fixture(Booking booking, BookingFlight bookingFlight, FlightSegment segment, BookingSeat bookingSeat) { }
}
