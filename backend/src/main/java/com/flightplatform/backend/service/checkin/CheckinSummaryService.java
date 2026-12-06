package com.flightplatform.backend.service.checkin;

import com.flightplatform.backend.dto.CheckinDtos;
import com.flightplatform.backend.entity.*;
import com.flightplatform.backend.repository.*;
import com.flightplatform.backend.service.AddonCodes;
import com.flightplatform.backend.service.AirportTime;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.*;
import java.util.stream.Collectors;

/**
 * Phase 3 step 0: the check-in summary of every direction of many bookings (the customer's booking list and details).
 * Same rules as {@code GET /bookings/{id}/checkin} ({@link CheckinWindow}), but loaded in five batch queries,
 * whatever the number of bookings.
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class CheckinSummaryService {
    private final BookingFlightRepository bookingFlightRepository;
    private final FlightSegmentRepository flightSegmentRepository;
    private final PassengerRepository passengerRepository;
    private final BookingAddonRepository bookingAddonRepository;
    private final CheckinRepository checkinRepository;
    private final CheckinAccess access;

    /** Directions of each booking, outbound first; a booking without directions maps to an empty list. */
    public Map<Long, List<CheckinDtos.DirectionSummary>> summaries(Collection<Booking> bookings) {
        Map<Long, List<CheckinDtos.DirectionSummary>> result = new LinkedHashMap<>();
        if (bookings.isEmpty()) return result;
        Map<Long, Booking> bookingsById = bookings.stream().collect(Collectors.toMap(Booking::getId, b -> b, (a, b) -> a, LinkedHashMap::new));
        bookingsById.keySet().forEach(id -> result.put(id, new ArrayList<>()));

        List<BookingFlight> directions = bookingFlightRepository.findWithFlightByBookingIds(bookingsById.keySet());
        if (directions.isEmpty()) return result;
        Set<Long> flightIds = directions.stream().map(direction -> direction.getFlight().getId()).collect(Collectors.toSet());
        Set<Long> directionIds = directions.stream().map(BookingFlight::getId).collect(Collectors.toSet());

        Map<Long, List<FlightSegment>> segmentsByFlight = flightSegmentRepository.findWithAirportsByFlightIds(flightIds).stream()
                .collect(Collectors.groupingBy(segment -> segment.getFlight().getId(), LinkedHashMap::new, Collectors.toList()));
        Map<Long, Set<Long>> passengersByBooking = new HashMap<>();
        for (Object[] row : passengerRepository.findIdsByBookingIds(bookingsById.keySet())) {
            passengersByBooking.computeIfAbsent((Long) row[0], id -> new HashSet<>()).add((Long) row[1]);
        }
        Map<Long, Set<Long>> priorityByDirection = new HashMap<>();
        for (Object[] row : bookingAddonRepository.findPassengerIdsWithAddonCode(directionIds, AddonCodes.PRIORITY_BOARDING)) {
            priorityByDirection.computeIfAbsent((Long) row[0], id -> new HashSet<>()).add((Long) row[1]);
        }
        Map<Long, Checkin> checkinByDirection = checkinRepository.findByBookingFlight_IdIn(directionIds).stream()
                .collect(Collectors.toMap(checkin -> checkin.getBookingFlight().getId(), checkin -> checkin));

        Instant now = access.instant();
        Map<Long, List<BookingFlight>> directionsByBooking = directions.stream()
                .collect(Collectors.groupingBy(direction -> direction.getBooking().getId()));
        directionsByBooking.forEach((bookingId, rows) -> {
            Booking booking = bookingsById.get(bookingId);
            List<BookingFlight> ordered = rows.stream()
                    .filter(row -> segmentsByFlight.containsKey(row.getFlight().getId()))
                    .sorted(Comparator.comparing((BookingFlight row) -> departure(segmentsByFlight.get(row.getFlight().getId()))))
                    .toList();
            Set<Long> passengers = passengersByBooking.getOrDefault(bookingId, Set.of());
            for (int index = 0; index < ordered.size(); index++) {
                BookingFlight direction = ordered.get(index);
                List<FlightSegment> segments = segmentsByFlight.get(direction.getFlight().getId());
                Set<Long> priority = priorityByDirection.getOrDefault(direction.getId(), Set.of());
                boolean allPriority = !passengers.isEmpty() && priority.containsAll(passengers);
                Checkin checkin = checkinByDirection.get(direction.getId());
                CheckinWindow.Result window = CheckinWindow.evaluate(now, departure(segments), allPriority, booking.getStatus(),
                        direction.getFlight().getStatus(), checkin == null ? null : checkin.getStatus(), access.properties());
                FlightSegment first = segments.getFirst();
                Airport origin = first.getOriginAirport();
                result.get(bookingId).add(new CheckinDtos.DirectionSummary(direction.getId(), index == 0 ? "OUTBOUND" : "RETURN",
                        checkin == null ? null : checkin.getId(), origin.getIataCode(), segments.getLast().getDestinationAirport().getIataCode(),
                        first.getDepartureTime(), window.state().name(), window.opensAt(), window.closesAt(),
                        AirportTime.atAirport(window.opensAt(), origin), AirportTime.atAirport(window.closesAt(), origin),
                        window.priorityWindow(), window.blockedReason()));
            }
        });
        return result;
    }

    private static Instant departure(List<FlightSegment> segments) {
        FlightSegment first = segments.getFirst();
        return AirportTime.toInstant(first.getDepartureTime(), first.getOriginAirport());
    }
}
