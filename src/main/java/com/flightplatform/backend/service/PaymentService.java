package com.flightplatform.backend.service;

import com.flightplatform.backend.entity.*;
import com.flightplatform.backend.exception.BusinessRuleException;
import com.flightplatform.backend.exception.InvalidOperationException;
import com.flightplatform.backend.exception.ResourceNotFoundException;
import com.flightplatform.backend.repository.BookingRepository;
import com.flightplatform.backend.repository.BookingFlightRepository;
import com.flightplatform.backend.repository.PassengerRepository;
import com.flightplatform.backend.repository.PaymentRepository;
import com.flightplatform.backend.repository.BookingSeatRepository;
import com.flightplatform.backend.repository.FlightSegmentRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class PaymentService {
    private final PaymentRepository paymentRepository;
    private final BookingRepository bookingRepository;
    private final BookingFlightRepository bookingFlightRepository;
    private final PassengerRepository passengerRepository;
    private final BookingSeatRepository bookingSeatRepository;
    private final FlightSegmentRepository flightSegmentRepository;
    private final BookingService bookingService;

    public Payment getById(Long id) { return paymentRepository.findById(id).orElseThrow(() -> new ResourceNotFoundException("Payment", id)); }
    public List<Payment> getByBooking(Long bookingId) {
        if (!bookingRepository.existsById(bookingId)) throw new ResourceNotFoundException("Booking", bookingId);
        return paymentRepository.findByBooking_Id(bookingId);
    }

    @Transactional
    public Payment createPayment(Long bookingId, PaymentMethod method) {
        if (method == null) throw new BusinessRuleException("Payment method is required");
        Booking booking = bookingRepository.findByIdForUpdate(bookingId).orElseThrow(() -> new ResourceNotFoundException("Booking", bookingId));
        if (booking.getStatus() != BookingStatus.PENDING) throw new InvalidOperationException("Only pending bookings can be paid");
        expireIfNeeded(booking, LocalDateTime.now());
        validateReadyForPayment(booking);
        if (bookingFlightRepository.countByBooking_Id(bookingId) == 0) throw new BusinessRuleException("Booking must include a flight before payment");
        if (passengerRepository.countByBooking_Id(bookingId) == 0) throw new BusinessRuleException("At least one passenger is required before payment");
        if (paymentRepository.existsByBooking_IdAndStatus(bookingId, PaymentStatus.PENDING)) {
            throw new InvalidOperationException("A payment is already pending for this booking");
        }
        if (paymentRepository.existsByBooking_IdAndStatus(bookingId, PaymentStatus.COMPLETED)) {
            throw new InvalidOperationException("Booking has already been paid successfully");
        }
        booking = bookingService.recalculateTotal(bookingId);
        BigDecimal amount = booking.getTotalPrice();
        if (amount == null || amount.signum() < 0) throw new BusinessRuleException("Booking total is invalid");
        Payment payment = new Payment();
        payment.setBooking(booking);
        payment.setAmount(amount);
        payment.setCurrency(booking.getCurrency() == null ? "EUR" : booking.getCurrency());
        payment.setPaymentMethod(method);
        payment.setStatus(PaymentStatus.PENDING);
        payment.setTransactionReference("SIM-" + UUID.randomUUID());
        return paymentRepository.save(payment);
    }

    @Transactional
    public Payment processSimulatedPayment(Long paymentId, boolean successful) {
        Payment payment = paymentRepository.findByIdForUpdate(paymentId)
                .orElseThrow(() -> new ResourceNotFoundException("Payment", paymentId));
        Booking booking = bookingRepository.findByIdForUpdate(payment.getBooking().getId())
                .orElseThrow(() -> new ResourceNotFoundException("Booking", payment.getBooking().getId()));
        if (payment.getStatus() != PaymentStatus.PENDING) throw new InvalidOperationException("Only pending payments can be processed");
        if (booking.getStatus() != BookingStatus.PENDING) throw new InvalidOperationException("Booking is no longer pending");
        if (successful && paymentRepository.existsByBooking_IdAndStatus(booking.getId(), PaymentStatus.COMPLETED)) {
            throw new InvalidOperationException("Booking already has a successful payment");
        }
        LocalDateTime now = LocalDateTime.now();
        boolean expired = booking.getExpiresAt() != null && !booking.getExpiresAt().isAfter(now);
        boolean canConfirm = successful && !expired;
        if (canConfirm) {
            try {
                validateReadyForPayment(booking);
            } catch (BusinessRuleException invalidBooking) {
                canConfirm = false;
            }
        }
        payment.setStatus(canConfirm ? PaymentStatus.COMPLETED : PaymentStatus.FAILED);
        payment.setPaymentDate(now);
        if (canConfirm) {
            booking.setStatus(BookingStatus.CONFIRMED);
            booking.setExpiresAt(null);
        } else {
            booking.setStatus(expired ? BookingStatus.EXPIRED : BookingStatus.CANCELLED);
            bookingSeatRepository.deleteByBookingFlight_Booking_Id(booking.getId());
        }
        paymentRepository.save(payment);
        bookingRepository.save(booking);
        return payment;
    }

    private void validateReadyForPayment(Booking booking) {
        List<BookingFlight> bookingFlights = bookingFlightRepository.findByBooking_Id(booking.getId());
        long passengerCount = passengerRepository.countByBooking_Id(booking.getId());
        if (passengerCount < 1 || bookingFlights.isEmpty()) throw new BusinessRuleException("Booking requires passengers and flights");
        for (BookingFlight bookingFlight : bookingFlights) {
            Flight flight = bookingFlight.getFlight();
            if (flight == null || !flight.isItineraryComplete()
                    || (flight.getStatus() != FlightStatus.SCHEDULED && flight.getStatus() != FlightStatus.DELAYED)
                    || flight.getDepartureTime() == null || !flight.getDepartureTime().isAfter(LocalDateTime.now())) {
                throw new InvalidOperationException("Booking contains a past or unavailable flight");
            }
            List<Long> segmentIds = flightSegmentRepository.findByFlight_IdOrderBySequenceNumberAsc(flight.getId())
                    .stream().map(FlightSegment::getId).toList();
            if (segmentIds.isEmpty()) throw new BusinessRuleException("Booking flight has no segments");
            var seats = bookingSeatRepository.findByBookingFlight_Id(bookingFlight.getId());
            if (seats.size() != passengerCount * segmentIds.size()) {
                throw new BusinessRuleException("Every passenger must have a seat on every flight segment before payment");
            }
            for (Long segmentId : segmentIds) {
                long segmentSeatCount = seats.stream().filter(seat -> seat.getFlightSegment() != null
                        && segmentId.equals(seat.getFlightSegment().getId())).count();
                if (segmentSeatCount != passengerCount) throw new BusinessRuleException("Seat assignments are incomplete for a flight segment");
            }
        }
    }

    private static void expireIfNeeded(Booking booking, LocalDateTime now) {
        if (booking.getExpiresAt() != null && !booking.getExpiresAt().isAfter(now)) {
            throw new InvalidOperationException("Booking reservation has expired; create a new booking");
        }
    }
}
