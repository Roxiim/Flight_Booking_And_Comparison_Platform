package com.flightplatform.backend.service;

import com.flightplatform.backend.entity.Aircraft;
import com.flightplatform.backend.entity.AircraftSeat;
import com.flightplatform.backend.entity.SeatCategory;
import com.flightplatform.backend.entity.Flight;
import com.flightplatform.backend.entity.FlightSegment;
import com.flightplatform.backend.exception.BusinessRuleException;
import com.flightplatform.backend.exception.ResourceNotFoundException;
import com.flightplatform.backend.repository.AircraftRepository;
import com.flightplatform.backend.repository.AircraftSeatRepository;
import com.flightplatform.backend.repository.BookingSeatRepository;
import com.flightplatform.backend.repository.FlightRepository;
import com.flightplatform.backend.repository.FlightSegmentRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class AircraftSeatService {
    private final AircraftSeatRepository seatRepository;
    private final AircraftRepository aircraftRepository;
    private final FlightRepository flightRepository;
    private final FlightSegmentRepository flightSegmentRepository;
    private final BookingSeatRepository bookingSeatRepository;

    public List<AircraftSeat> getByAircraft(Long aircraftId) {
        if (!aircraftRepository.existsById(aircraftId)) throw new ResourceNotFoundException("Aircraft", aircraftId);
        return seatRepository.findByAircraft_Id(aircraftId);
    }

    public List<AircraftSeat> getAvailableForFlight(Long flightId) {
        Flight flight = flightRepository.findById(flightId).orElseThrow(() -> new ResourceNotFoundException("Flight", flightId));
        if (!flight.isItineraryComplete() || flight.getSegments().size() != 1) {
            throw new BusinessRuleException("Choose a flight segment to view seats for this itinerary");
        }
        return getAvailableForSegment(flight.getSegments().getFirst().getId());
    }

    public List<AircraftSeat> getAvailableForSegment(Long segmentId) {
        FlightSegment segment = flightSegmentRepository.findById(segmentId)
                .orElseThrow(() -> new ResourceNotFoundException("Flight segment", segmentId));
        Flight flight = segment.getFlight();
        if (flight.getStatus() == null || flight.getStatus() == com.flightplatform.backend.entity.FlightStatus.CANCELLED
                || flight.getStatus() == com.flightplatform.backend.entity.FlightStatus.COMPLETED || !flight.isItineraryComplete()) {
            throw new BusinessRuleException("Seats are not available for this flight");
        }
        Set<Long> occupiedSeatIds = bookingSeatRepository.findByFlightSegment_Id(segmentId).stream()
                .map(bookingSeat -> bookingSeat.getAircraftSeat().getId()).collect(Collectors.toSet());
        return seatRepository.findByAircraft_Id(segment.getAircraft().getId()).stream()
                .filter(seat -> !occupiedSeatIds.contains(seat.getId()))
                .toList();
    }

    @Transactional
    public AircraftSeat addSeat(Long aircraftId, AircraftSeat seat) {
        if (seat == null) throw new BusinessRuleException("Aircraft seat is required");
        Aircraft aircraft = aircraftRepository.findByIdForUpdate(aircraftId).orElseThrow(() -> new ResourceNotFoundException("Aircraft", aircraftId));
        String number = AirlineService.requireText(seat.getSeatNumber(), "Seat number").toUpperCase();
        if (seat.getCabinClass() == null) throw new BusinessRuleException("Cabin class is required");
        if (seatRepository.existsByAircraft_IdAndSeatNumberIgnoreCase(aircraftId, number)) throw new BusinessRuleException("Seat number already exists for this aircraft");
        if (seatRepository.countByAircraft_Id(aircraftId) >= aircraft.getTotalSeats()) throw new BusinessRuleException("Aircraft seat configuration exceeds total seat capacity");
        seat.setId(null);
        seat.setAircraft(aircraft);
        seat.setSeatNumber(number);
        normalizeLayout(seat, number, null);
        if (seat.getSeatCategory() == null) seat.setSeatCategory(SeatCategory.STANDARD);
        if (seat.getAdditionalPrice() == null || seat.getAdditionalPrice().signum() < 0) {
            throw new BusinessRuleException("Seat additional price cannot be negative");
        }
        return seatRepository.save(seat);
    }

    @Transactional
    public AircraftSeat updateSeat(Long seatId, AircraftSeat changes) {
        AircraftSeat existing = seatRepository.findById(seatId)
                .orElseThrow(() -> new ResourceNotFoundException("Aircraft seat", seatId));
        aircraftRepository.findByIdForUpdate(existing.getAircraft().getId())
                .orElseThrow(() -> new ResourceNotFoundException("Aircraft", existing.getAircraft().getId()));
        if (bookingSeatRepository.existsByAircraftSeat_Id(seatId)) {
            throw new BusinessRuleException("Seat configuration cannot change because booking history references this seat");
        }
        changes.setAircraft(existing.getAircraft());
        String number = AirlineService.requireText(changes.getSeatNumber(), "Seat number").toUpperCase();
        normalizeLayout(changes, number, seatId);
        if (seatRepository.existsByAircraft_IdAndSeatNumberIgnoreCaseAndIdNot(existing.getAircraft().getId(), number, seatId)) {
            throw new BusinessRuleException("Seat number already exists for this aircraft");
        }
        if (seatRepository.existsByAircraft_IdAndSeatColumnIgnoreCaseAndRowNumberAndIdNot(
                existing.getAircraft().getId(), changes.getSeatColumn(), changes.getRowNumber(), seatId)) {
            throw new BusinessRuleException("Another seat already occupies this row and column");
        }
        if (changes.getCabinClass() == null) throw new BusinessRuleException("Cabin class is required");
        if (changes.getAdditionalPrice() == null || changes.getAdditionalPrice().signum() < 0) {
            throw new BusinessRuleException("Seat additional price cannot be negative");
        }
        existing.setSeatNumber(number);
        existing.setRowNumber(changes.getRowNumber());
        existing.setSeatColumn(changes.getSeatColumn());
        existing.setCabinClass(changes.getCabinClass());
        existing.setSeatType(changes.getSeatType());
        existing.setSeatCategory(changes.getSeatCategory() == null ? SeatCategory.STANDARD : changes.getSeatCategory());
        existing.setAdditionalPrice(changes.getAdditionalPrice());
        return seatRepository.save(existing);
    }

    @Transactional
    public void removeSeat(Long seatId) {
        AircraftSeat seat = seatRepository.findById(seatId).orElseThrow(() -> new ResourceNotFoundException("Aircraft seat", seatId));
        if (bookingSeatRepository.existsByAircraftSeat_Id(seatId)) throw new BusinessRuleException("Seat cannot be removed while a booking references it");
        seatRepository.delete(seat);
    }

    private void normalizeLayout(AircraftSeat seat, String seatNumber, Long excludedSeatId) {
        if (!seatNumber.matches("\\d{1,3}[A-Z]{1,3}")) {
            throw new BusinessRuleException("Seat number must contain a row and column, for example 12A");
        }
        int split = 0;
        while (split < seatNumber.length() && Character.isDigit(seatNumber.charAt(split))) split++;
        if (split == 0 || split == seatNumber.length()) {
            throw new BusinessRuleException("Seat number must contain a row and column, for example 12A");
        }
        int row = Integer.parseInt(seatNumber.substring(0, split));
        String column = seatNumber.substring(split);
        if (row > seat.getAircraft().getTotalSeats()) {
            throw new BusinessRuleException("Seat row cannot exceed the aircraft seat capacity");
        }
        if (seat.getRowNumber() > 0 && seat.getRowNumber() != row) {
            throw new BusinessRuleException("Seat row must match the row in the seat number");
        }
        if (seat.getSeatColumn() != null && !seat.getSeatColumn().isBlank()
                && !seat.getSeatColumn().equalsIgnoreCase(column)) {
            throw new BusinessRuleException("Seat column must match the column in the seat number");
        }
        seat.setRowNumber(row);
        seat.setSeatColumn(column);
        boolean duplicatePosition = excludedSeatId == null
                ? seatRepository.existsByAircraft_IdAndSeatColumnIgnoreCaseAndRowNumber(seat.getAircraft().getId(), column, row)
                : seatRepository.existsByAircraft_IdAndSeatColumnIgnoreCaseAndRowNumberAndIdNot(seat.getAircraft().getId(), column, row, excludedSeatId);
        if (duplicatePosition) {
            throw new BusinessRuleException("Another seat already occupies this row and column");
        }
    }
}
