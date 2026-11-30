package com.flightplatform.backend.service;

import com.flightplatform.backend.entity.*;
import com.flightplatform.backend.dto.BookingSeatDtos;
import com.flightplatform.backend.exception.BusinessRuleException;
import com.flightplatform.backend.exception.DuplicateResourceException;
import com.flightplatform.backend.exception.InvalidOperationException;
import com.flightplatform.backend.exception.ResourceNotFoundException;
import com.flightplatform.backend.repository.*;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.math.BigDecimal;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class BookingSeatService {
    private final BookingSeatRepository bookingSeatRepository;
    private final BookingFlightRepository bookingFlightRepository;
    private final BookingRepository bookingRepository;
    private final PassengerRepository passengerRepository;
    private final AircraftSeatRepository aircraftSeatRepository;
    private final FlightRepository flightRepository;
    private final FlightSegmentRepository flightSegmentRepository;
    private final BookingService bookingService;

    @Transactional
    public List<AircraftSeat> getAvailableSeats(Long segmentId) {
        FlightSegment segment = flightSegmentRepository.findById(segmentId)
                .orElseThrow(() -> new ResourceNotFoundException("Flight segment", segmentId));
        Flight flight = segment.getFlight();
        flight = lockFlight(flight.getId());
        bookingService.expirePendingReservationsForFlight(flight.getId(), java.time.LocalDateTime.now());
        Set<Long> occupied = bookingSeatRepository.findByFlightSegment_Id(segmentId).stream()
                .map(seat -> seat.getAircraftSeat().getId()).collect(Collectors.toSet());
        return aircraftSeatRepository.findByAircraft_Id(segment.getAircraft().getId()).stream()
                .filter(seat -> !occupied.contains(seat.getId())).toList();
    }

    @Transactional
    public BookingSeatDtos.SeatMapResponse getSeatMap(Long flightId, Long segmentId) {
        Flight flight = lockFlight(flightId);
        FlightSegment segment = findSegment(segmentId);
        if (segment.getFlight() == null || !flightId.equals(segment.getFlight().getId())) {
            throw new BusinessRuleException("Selected segment does not belong to this itinerary");
        }
        bookingService.expirePendingReservationsForFlight(flightId, java.time.LocalDateTime.now());
        Set<Long> occupied = bookingSeatRepository.findByFlightSegment_Id(segmentId).stream()
                .map(seat -> seat.getAircraftSeat().getId()).collect(Collectors.toSet());
        List<BookingSeatDtos.SeatAvailability> seats = aircraftSeatRepository.findByAircraft_Id(segment.getAircraft().getId())
                .stream().map(seat -> new BookingSeatDtos.SeatAvailability(seat.getId(), seat.getSeatNumber(),
                        seat.getCabinClass(), seat.getSeatType(), !occupied.contains(seat.getId()), seat.getRowNumber(),
                        seat.getSeatColumn(), seat.getSeatCategory(), seat.getAdditionalPrice()))
                .toList();
        return new BookingSeatDtos.SeatMapResponse(flightId, segmentId, segment.getSequenceNumber(),
                segment.getAircraft().getId(), segment.getAircraft().getModel(), segment.getAircraft().getAisleAfterColumns(), seats);
    }

    public List<BookingSeat> getByBookingFlight(Long bookingFlightId) {
        if (!bookingFlightRepository.existsById(bookingFlightId)) throw new ResourceNotFoundException("Booking flight", bookingFlightId);
        return bookingSeatRepository.findByBookingFlight_Id(bookingFlightId).stream()
                .peek(seat -> {
                    seat.getPassenger().getFirstName();
                    seat.getAircraftSeat().getSeatNumber();
                    if (seat.getFlightSegment() != null) seat.getFlightSegment().getSequenceNumber();
                }).toList();
    }

    @Transactional
    public BookingSeat reserveSeat(Long bookingFlightId, Long flightSegmentId, Long passengerId, Long aircraftSeatId, BigDecimal seatPrice) {
        BookingFlight bookingFlight = bookingFlightRepository.findById(bookingFlightId)
                .orElseThrow(() -> new ResourceNotFoundException("Booking flight", bookingFlightId));
        FlightSegment segment = findSegment(flightSegmentId);
        Flight flight = lockFlight(bookingFlight.getFlight().getId());
        bookingService.expirePendingReservationsForFlight(flight.getId(), java.time.LocalDateTime.now());
        Booking booking = lockPendingBooking(bookingFlight.getBooking().getId());
        Passenger passenger = passengerRepository.findById(passengerId).orElseThrow(() -> new ResourceNotFoundException("Passenger", passengerId));
        AircraftSeat aircraftSeat = aircraftSeatRepository.findById(aircraftSeatId)
                .orElseThrow(() -> new ResourceNotFoundException("Aircraft seat", aircraftSeatId));
        validateAssignment(bookingFlight, booking, passenger, flight, segment, aircraftSeat, seatPrice);
        if (bookingSeatRepository.existsByFlightSegment_IdAndAircraftSeat_Id(segment.getId(), aircraftSeatId)) {
            throw new DuplicateResourceException("Seat is already reserved for this flight segment");
        }
        if (bookingSeatRepository.existsByBookingFlight_IdAndFlightSegment_IdAndPassenger_Id(bookingFlightId, segment.getId(), passengerId)) {
            throw new DuplicateResourceException("Passenger already has a seat for this flight segment");
        }
        BookingSeat seat = new BookingSeat();
        seat.setBookingFlight(bookingFlight);
        seat.setFlight(flight);
        seat.setFlightSegment(segment);
        seat.setPassenger(passenger);
        seat.setAircraftSeat(aircraftSeat);
        seat.setSeatPrice(aircraftSeat.getAdditionalPrice());
        BookingSeat saved = bookingSeatRepository.saveAndFlush(seat);
        bookingService.recalculateTotal(booking.getId());
        return saved;
    }

    @Transactional
    public BookingSeat changeSeat(Long bookingFlightId, Long flightSegmentId, Long passengerId, Long newAircraftSeatId, BigDecimal seatPrice) {
        BookingFlight bookingFlight = bookingFlightRepository.findById(bookingFlightId)
                .orElseThrow(() -> new ResourceNotFoundException("Booking flight", bookingFlightId));
        FlightSegment segment = findSegment(flightSegmentId);
        Flight flight = lockFlight(bookingFlight.getFlight().getId());
        bookingService.expirePendingReservationsForFlight(flight.getId(), java.time.LocalDateTime.now());
        Booking booking = lockPendingBooking(bookingFlight.getBooking().getId());
        Passenger passenger = passengerRepository.findById(passengerId).orElseThrow(() -> new ResourceNotFoundException("Passenger", passengerId));
        AircraftSeat newSeat = aircraftSeatRepository.findById(newAircraftSeatId)
                .orElseThrow(() -> new ResourceNotFoundException("Aircraft seat", newAircraftSeatId));
        BookingSeat existing = bookingSeatRepository.findByBookingFlight_IdAndFlightSegment_IdAndPassenger_Id(bookingFlightId, segment.getId(), passengerId)
                .orElseThrow(() -> new ResourceNotFoundException("Seat assignment for passenger", passengerId));
        validateAssignment(bookingFlight, booking, passenger, flight, segment, newSeat, seatPrice);
        if (!existing.getAircraftSeat().getId().equals(newAircraftSeatId)
                && bookingSeatRepository.existsByFlightSegment_IdAndAircraftSeat_Id(segment.getId(), newAircraftSeatId)) {
            throw new DuplicateResourceException("Seat is already reserved for this flight segment");
        }
        existing.setAircraftSeat(newSeat);
        existing.setSeatPrice(newSeat.getAdditionalPrice());
        BookingSeat saved = bookingSeatRepository.saveAndFlush(existing);
        bookingService.recalculateTotal(booking.getId());
        return saved;
    }

    @Transactional
    public void releaseSeat(Long bookingSeatId) {
        BookingSeat seat = bookingSeatRepository.findById(bookingSeatId)
                .orElseThrow(() -> new ResourceNotFoundException("Booking seat", bookingSeatId));
        flightRepository.findByIdForUpdate(seat.getFlight().getId())
                .orElseThrow(() -> new ResourceNotFoundException("Flight", seat.getFlight().getId()));
        Booking booking = lockPendingBooking(seat.getBookingFlight().getBooking().getId());
        bookingSeatRepository.delete(seat);
        bookingService.recalculateTotal(booking.getId());
    }

    private Flight lockFlight(Long flightId) {
        Flight flight = flightRepository.findByIdForUpdate(flightId).orElseThrow(() -> new ResourceNotFoundException("Flight", flightId));
        ensureBookableFlight(flight);
        return flight;
    }

    private Booking lockPendingBooking(Long bookingId) {
        Booking booking = bookingRepository.findByIdForUpdate(bookingId).orElseThrow(() -> new ResourceNotFoundException("Booking", bookingId));
        if (booking.getStatus() != BookingStatus.PENDING) throw new InvalidOperationException("Seats can only be changed on pending bookings");
        return booking;
    }

    private static void ensureBookableFlight(Flight flight) {
        if (!flight.isItineraryComplete() || (flight.getStatus() != FlightStatus.SCHEDULED && flight.getStatus() != FlightStatus.DELAYED)) {
            throw new InvalidOperationException("Seats cannot be assigned to an unavailable flight");
        }
        if (flight.getDepartureTime() == null || !AirportTime.toInstant(flight.getDepartureTime(), flight.getOriginAirport()).isAfter(java.time.Instant.now())) {
            throw new InvalidOperationException("Past flights cannot be booked");
        }
    }

    private FlightSegment findSegment(Long segmentId) {
        return flightSegmentRepository.findById(segmentId).orElseThrow(() -> new ResourceNotFoundException("Flight segment", segmentId));
    }

    private static void validateAssignment(BookingFlight bookingFlight, Booking booking, Passenger passenger,
            Flight flight, FlightSegment segment, AircraftSeat seat, BigDecimal price) {
        if (!bookingFlight.getBooking().getId().equals(booking.getId()) || !bookingFlight.getFlight().getId().equals(flight.getId())) {
            throw new BusinessRuleException("Booking-flight association is inconsistent");
        }
        if (segment.getFlight() == null || !segment.getFlight().getId().equals(flight.getId())) {
            throw new BusinessRuleException("Selected segment does not belong to the booked itinerary");
        }
        if (!passenger.getBooking().getId().equals(booking.getId())) throw new BusinessRuleException("Passenger must belong to the booking");
        if (!seat.getAircraft().getId().equals(segment.getAircraft().getId())) throw new BusinessRuleException("Seat does not belong to the aircraft assigned to this segment");
        if (price != null && price.signum() < 0) throw new BusinessRuleException("Seat price cannot be negative");
    }
}
