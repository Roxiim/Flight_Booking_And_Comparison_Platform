package com.flightplatform.backend.service;

import com.flightplatform.backend.entity.BookingStatus;
import com.flightplatform.backend.entity.CabinClass;
import com.flightplatform.backend.entity.FlightSegment;
import com.flightplatform.backend.exception.BusinessRuleException;
import com.flightplatform.backend.repository.AircraftSeatRepository;
import com.flightplatform.backend.repository.PassengerRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.time.LocalDateTime;
import java.util.Collection;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Check-in phase 1 (§3.5, D-CI-4): with optional seats the capacity of a cabin on a segment is counted per passenger.
 * Every passenger of an active booking (confirmed, or pending and not expired) uses one place on every segment of the
 * booked itinerary: in the cabin of the seat chosen on that segment, otherwise in the cabin of the booking direction.
 * Callers hold the flight lock ({@code findByIdForUpdate}) around the change and the check.
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class SeatCapacityService {
    static final List<BookingStatus> INACTIVE_STATUSES = List.of(BookingStatus.CANCELLED, BookingStatus.EXPIRED);

    private final PassengerRepository passengerRepository;
    private final AircraftSeatRepository aircraftSeatRepository;

    /** Seats per cabin, per aircraft. */
    public Map<Long, Map<CabinClass, Integer>> seatsByAircraft(Collection<Long> aircraftIds) {
        Map<Long, Map<CabinClass, Integer>> counts = new HashMap<>();
        if (aircraftIds.isEmpty()) return counts;
        aircraftSeatRepository.findByAircraft_IdIn(aircraftIds).forEach(seat -> counts
                .computeIfAbsent(seat.getAircraft().getId(), ignored -> new EnumMap<>(CabinClass.class))
                .merge(seat.getCabinClass(), 1, Integer::sum));
        return counts;
    }

    /** Passengers of active bookings per cabin, per segment. */
    public Map<Long, Map<CabinClass, Integer>> passengersBySegment(Collection<Long> segmentIds) {
        Map<Long, Map<CabinClass, Integer>> occupancy = new HashMap<>();
        if (segmentIds.isEmpty()) return occupancy;
        passengerRepository.countActivePassengersBySegment(segmentIds, INACTIVE_STATUSES, BookingStatus.PENDING, LocalDateTime.now())
                .forEach(row -> occupancy.computeIfAbsent(row.getSegmentId(), ignored -> new EnumMap<>(CabinClass.class))
                        .merge(row.getCabinClass(), Math.toIntExact(row.getPassengers()), Integer::sum));
        return occupancy;
    }

    /** Snapshot taken under the flight lock before a change; pass it to {@link #requireNoNewOverbooking}. */
    public Map<Long, Map<CabinClass, Integer>> snapshot(List<FlightSegment> segments) {
        return passengersBySegment(segments.stream().map(FlightSegment::getId).toList());
    }

    /**
     * After the change has been flushed: refuses it if a cabin now holds more passengers than it has seats and the
     * change increased that number. A cabin that was already over capacity (legacy data) does not block changes that
     * do not add to it.
     */
    public void requireNoNewOverbooking(List<FlightSegment> segments, Map<Long, Map<CabinClass, Integer>> before) {
        Map<Long, Map<CabinClass, Integer>> seats = seatsByAircraft(segments.stream().map(s -> s.getAircraft().getId()).distinct().toList());
        Map<Long, Map<CabinClass, Integer>> after = snapshot(segments);
        for (FlightSegment segment : segments) {
            Map<CabinClass, Integer> now = after.getOrDefault(segment.getId(), Map.of());
            Map<CabinClass, Integer> previous = before.getOrDefault(segment.getId(), Map.of());
            Map<CabinClass, Integer> capacity = seats.getOrDefault(segment.getAircraft().getId(), Map.of());
            for (Map.Entry<CabinClass, Integer> entry : now.entrySet()) {
                int passengers = entry.getValue();
                if (passengers > capacity.getOrDefault(entry.getKey(), 0) && passengers > previous.getOrDefault(entry.getKey(), 0)) {
                    throw new BusinessRuleException("The " + entry.getKey().name().toLowerCase().replace('_', ' ')
                            + " cabin is full on flight " + segment.getFlightNumber());
                }
            }
        }
    }
}
