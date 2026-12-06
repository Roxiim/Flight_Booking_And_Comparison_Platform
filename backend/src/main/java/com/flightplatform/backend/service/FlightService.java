package com.flightplatform.backend.service;

import com.flightplatform.backend.entity.*;
import com.flightplatform.backend.exception.BusinessRuleException;
import com.flightplatform.backend.exception.ResourceNotFoundException;
import com.flightplatform.backend.repository.*;
import jakarta.persistence.criteria.Join;
import jakarta.persistence.criteria.JoinType;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;
import jakarta.persistence.criteria.Subquery;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class FlightService {
    private final FlightRepository flightRepository;
    private final AirlineRepository airlineRepository;
    private final AircraftRepository aircraftRepository;
    private final AirportRepository airportRepository;
    private final FlightFareRepository fareRepository;
    private final FlightServiceRepository flightServiceRepository;
    private final FlightServiceAssociationService flightServiceAssociationService;
    private final BookingFlightRepository bookingFlightRepository;
    private final BookingSeatRepository bookingSeatRepository;
    private final SeatCapacityService seatCapacityService;
    private final AircraftSeatRepository aircraftSeatRepository;
    private final BookingService bookingService;
    private final FlightAddonPriceRepository flightAddonPriceRepository;
    private final com.flightplatform.backend.repository.FlightSegmentRepository flightSegmentRepository;

    public Flight getById(Long id) {
        Flight flight = flightRepository.findWithDetailsById(id).orElseThrow(() -> new ResourceNotFoundException("Flight", id));
        flight.getFares().forEach(FlightFare::getId);
        flight.getFlightServices().forEach(association -> association.getService().getName());
        initializeSegments(flight);
        return flight;
    }

    public Page<Flight> searchFlights(String originIata, String destinationIata, LocalDate departureDate,
            Long airlineId, LocalDateTime departureFrom, LocalDateTime departureTo,
            LocalDateTime arrivalFrom, LocalDateTime arrivalTo, BigDecimal minPrice, BigDecimal maxPrice,
            Integer numberOfStops, CabinClass cabinClass, Pageable pageable) {
        if (originIata == null || originIata.isBlank() || destinationIata == null || destinationIata.isBlank() || departureDate == null) {
            throw new BusinessRuleException("Origin, destination and departure date are required");
        }
        if (originIata.equalsIgnoreCase(destinationIata)) throw new BusinessRuleException("Origin and destination must differ");
        if (pageable == null) throw new BusinessRuleException("Page request is required");
        if (minPrice != null && minPrice.signum() < 0 || maxPrice != null && maxPrice.signum() < 0) throw new BusinessRuleException("Price filters cannot be negative");
        if (minPrice != null && maxPrice != null && minPrice.compareTo(maxPrice) > 0) throw new BusinessRuleException("Minimum price cannot exceed maximum price");
        if (numberOfStops != null && numberOfStops < 0) throw new BusinessRuleException("Number of stops cannot be negative");
        if (departureFrom != null && departureTo != null && departureFrom.isAfter(departureTo)) throw new BusinessRuleException("Departure range is invalid");
        if (arrivalFrom != null && arrivalTo != null && arrivalFrom.isAfter(arrivalTo)) throw new BusinessRuleException("Arrival range is invalid");

        Specification<Flight> specification = (root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            predicates.add(cb.equal(cb.upper(root.get("originAirport").get("iataCode")), originIata.trim().toUpperCase()));
            predicates.add(cb.equal(cb.upper(root.get("destinationAirport").get("iataCode")), destinationIata.trim().toUpperCase()));
            LocalDateTime dayStart = departureDate.atStartOfDay();
            predicates.add(cb.greaterThanOrEqualTo(root.get("departureTime"), dayStart));
            predicates.add(cb.lessThan(root.get("departureTime"), dayStart.plusDays(1)));
            predicates.add(root.get("status").in(FlightStatus.SCHEDULED, FlightStatus.DELAYED));
            predicates.add(cb.isTrue(root.get("itineraryComplete")));
            if (airlineId != null) predicates.add(cb.equal(root.get("airline").get("id"), airlineId));
            if (departureFrom != null) predicates.add(cb.greaterThanOrEqualTo(root.get("departureTime"), departureFrom));
            if (departureTo != null) predicates.add(cb.lessThanOrEqualTo(root.get("departureTime"), departureTo));
            if (arrivalFrom != null) predicates.add(cb.greaterThanOrEqualTo(root.get("arrivalTime"), arrivalFrom));
            if (arrivalTo != null) predicates.add(cb.lessThanOrEqualTo(root.get("arrivalTime"), arrivalTo));
            if (numberOfStops != null) predicates.add(cb.equal(root.get("numberOfStops"), numberOfStops));
            if (minPrice != null || maxPrice != null) {
                Join<Flight, FlightFare> fare = root.join("fares", JoinType.INNER);
                if (minPrice != null) predicates.add(cb.greaterThanOrEqualTo(fare.get("price"), minPrice));
                if (maxPrice != null) predicates.add(cb.lessThanOrEqualTo(fare.get("price"), maxPrice));
            }
            if (cabinClass != null) predicates.add(hasCabinOnEverySegment(root, query, cb, cabinClass));
            query.distinct(true);
            return cb.and(predicates.toArray(Predicate[]::new));
        };
        Page<Flight> results = flightRepository.findAll(specification, pageable);
        results.getContent().forEach(flight -> {
            flight.getAirline().getName();
            flight.getAircraft().getModel();
            flight.getOriginAirport().getIataCode();
            flight.getDestinationAirport().getIataCode();
            flight.getFares().forEach(FlightFare::getId);
            initializeSegments(flight);
        });
        return results;
    }

    @Transactional
    public Flight create(Flight flight) {
        normalizeAndValidate(flight);
        requireFutureDeparture(flight);
        requireUniqueFlightNumbers(flight, null);
        flight.setId(null);
        if (flight.getStatus() == null) flight.setStatus(FlightStatus.SCHEDULED);
        Flight saved = flightRepository.save(flight);
        flightServiceAssociationService.attachGlobalServicesToFlight(saved.getId());
        return saved;
    }

    @Transactional
    public Flight update(Long id, Flight changes) {
        Flight existing = flightRepository.findById(id).orElseThrow(() -> new ResourceNotFoundException("Flight", id));
        requireOpen(existing); // A-03 (DA-5): CANCELLED and COMPLETED are final.
        if ((changes.getSegments() == null || changes.getSegments().isEmpty())
                && (!existing.isItineraryComplete() || existing.getSegments().size() > 1)) {
            throw new BusinessRuleException("An incomplete or connecting itinerary must be updated with all segment details");
        }
        normalizeAndValidate(changes);
        boolean routeChanged = !sameSegmentPlan(existing.getSegments(), changes.getSegments());
        if (routeChanged && bookingFlightRepository.existsByFlight_Id(id)) {
            throw new BusinessRuleException("Flight segments cannot change after bookings exist");
        }
        if (routeChanged) requireFutureDeparture(changes); // A-04: new times cannot be in the past.
        if (routeChanged) requireUniqueFlightNumbers(changes, id); // A-15
        existing.setAirline(changes.getAirline());
        existing.setAircraft(changes.getAircraft());
        existing.setOriginAirport(changes.getOriginAirport());
        existing.setDestinationAirport(changes.getDestinationAirport());
        existing.setFlightNumber(changes.getFlightNumber().trim());
        existing.setDepartureTime(changes.getDepartureTime());
        existing.setArrivalTime(changes.getArrivalTime());
        existing.setDepartureTimeUtc(changes.getDepartureTimeUtc());
        existing.setArrivalTimeUtc(changes.getArrivalTimeUtc());
        // Same legs: fill UTC values that older rows (seed, earlier app versions) may lack.
        if (!routeChanged) existing.getSegments().forEach(FlightService::fillUtc);
        existing.setNumberOfStops(changes.getNumberOfStops());
        existing.setItineraryComplete(true);
        FlightStatus requested = changes.getStatus() == null ? existing.getStatus() : changes.getStatus();
        if (requested == FlightStatus.COMPLETED && existing.getStatus() != FlightStatus.COMPLETED
                && AirportTime.toInstant(changes.getDepartureTime(), changes.getOriginAirport()).isAfter(java.time.Instant.now())) {
            throw new BusinessRuleException("A flight that has not departed yet cannot be marked as completed");
        }
        boolean cancelling = requested == FlightStatus.CANCELLED && existing.getStatus() != FlightStatus.CANCELLED;
        if (!cancelling) existing.setStatus(requested);
        // M-3: a generated flight edited by hand is no longer rewritten by schedule changes.
        if (existing.getSchedule() != null) existing.setScheduleDetached(true);
        if (routeChanged) {
            // P-05: remove the old legs first; inserting before deleting violates (flight_id, sequence_number).
            existing.getSegments().clear();
            flightRepository.saveAndFlush(existing);
            changes.getSegments().forEach(segment -> { segment.setFlight(existing); existing.getSegments().add(segment); });
        }
        Flight saved = flightRepository.save(existing);
        // D7: every cancellation goes through cancel(): bookings cancelled and refunded in the same transaction.
        return cancelling ? cancel(id) : saved;
    }

    /** DA-11: an open flight moves between SCHEDULED and DELAYED; times stay as they are. */
    @Transactional
    public Flight changeStatus(Long id, FlightStatus status) {
        if (status != FlightStatus.SCHEDULED && status != FlightStatus.DELAYED) {
            throw new BusinessRuleException("Only SCHEDULED and DELAYED can be set here; use the cancel action to cancel a flight");
        }
        Flight flight = flightRepository.findById(id).orElseThrow(() -> new ResourceNotFoundException("Flight", id));
        requireOpen(flight);
        flight.setStatus(status);
        if (flight.getSchedule() != null) flight.setScheduleDetached(true); // M-3
        return flightRepository.save(flight);
    }

    @Transactional
    public void delete(Long id) {
        Flight flight = flightRepository.findById(id).orElseThrow(() -> new ResourceNotFoundException("Flight", id));
        // DD-3 = A: a flight with bookings is cancelled, never deleted; schedule-generated flights would be recreated.
        if (bookingFlightRepository.existsByFlight_Id(id) || bookingSeatRepository.countByFlight_Id(id) > 0) {
            throw new BusinessRuleException("This flight has bookings; cancel it instead of deleting it");
        }
        if (flight.getSchedule() != null) {
            throw new BusinessRuleException("This flight is managed by a recurring schedule; cancel it instead of deleting it");
        }
        flightAddonPriceRepository.deleteAllForFlight(id);
        flightServiceRepository.deleteAllForFlight(id);
        fareRepository.deleteAllForFlight(id);
        flightRepository.deleteById(id);
    }

    @Transactional
    public Flight cancel(Long id) {
        Flight flight = getById(id);
        if (flight.getStatus() == FlightStatus.CANCELLED) {
            throw new BusinessRuleException("Flight is already cancelled");
        }
        if (flight.getStatus() == FlightStatus.COMPLETED) {
            throw new BusinessRuleException("A completed flight cannot be cancelled");
        }
        flight.setStatus(FlightStatus.CANCELLED);
        Flight saved = flightRepository.save(flight);
        // D7: cancel and refund the affected bookings atomically, in the same transaction.
        bookingService.cancelBookingsForCancelledFlight(id);
        return saved;
    }

    public boolean hasAvailability(Long flightId) {
        Flight flight = flightRepository.findById(flightId).orElseThrow(() -> new ResourceNotFoundException("Flight", flightId));
        if (!flight.isItineraryComplete() || (flight.getStatus() != FlightStatus.SCHEDULED && flight.getStatus() != FlightStatus.DELAYED)) return false;
        // Check-in phase 1: passengers without a seat use capacity too.
        var occupancy = seatCapacityService.snapshot(flight.getSegments());
        return !flight.getSegments().isEmpty() && flight.getSegments().stream().allMatch(segment ->
                aircraftSeatRepository.countByAircraft_Id(segment.getAircraft().getId())
                        > occupancy.getOrDefault(segment.getId(), java.util.Map.of()).values().stream().mapToInt(Integer::intValue).sum());
    }

    private void normalizeAndValidate(Flight flight) {
        if (flight == null) throw new BusinessRuleException("Flight is required");
        List<FlightSegment> segments = flight.getSegments();
        if (segments == null || segments.isEmpty()) {
            if (flight.getAirline() == null || flight.getAircraft() == null || flight.getOriginAirport() == null || flight.getDestinationAirport() == null
                    || flight.getDepartureTime() == null || flight.getArrivalTime() == null || flight.getFlightNumber() == null) {
                throw new BusinessRuleException("Provide one or more flight segments to create a complete itinerary");
            }
            FlightSegment direct = new FlightSegment();
            direct.setSequenceNumber(1); direct.setAirline(flight.getAirline()); direct.setAircraft(flight.getAircraft());
            direct.setOriginAirport(flight.getOriginAirport()); direct.setDestinationAirport(flight.getDestinationAirport());
            direct.setFlightNumber(flight.getFlightNumber()); direct.setDepartureTime(flight.getDepartureTime()); direct.setArrivalTime(flight.getArrivalTime());
            segments = new ArrayList<>(List.of(direct)); flight.setSegments(segments);
        }
        if (segments.size() > 8) throw new BusinessRuleException("An itinerary cannot contain more than eight segments");
        for (int i = 0; i < segments.size(); i++) {
            FlightSegment segment = segments.get(i);
            if (segment.getSequenceNumber() == null || segment.getSequenceNumber() != i + 1) {
                throw new BusinessRuleException("Flight segment sequence numbers must be contiguous and start at 1");
            }
            if (segment.getAirline() == null || segment.getAircraft() == null || segment.getOriginAirport() == null || segment.getDestinationAirport() == null
                    || segment.getAirline().getId() == null || segment.getAircraft().getId() == null
                    || segment.getOriginAirport().getId() == null || segment.getDestinationAirport().getId() == null) {
                throw new BusinessRuleException("Every segment must reference an existing airline, aircraft and pair of airports");
            }
            AirlineService.requireText(segment.getFlightNumber(), "Segment flight number");
            if (segment.getDepartureTime() == null || segment.getArrivalTime() == null) throw new BusinessRuleException("Every segment requires departure and arrival times");
            if (segment.getOriginAirport().getId().equals(segment.getDestinationAirport().getId())) {
                throw new BusinessRuleException("A segment origin and destination must differ");
            }
            segment.setAirline(airlineRepository.findById(segment.getAirline().getId()).orElseThrow(() -> new ResourceNotFoundException("Airline", segment.getAirline().getId())));
            segment.setAircraft(aircraftRepository.findById(segment.getAircraft().getId()).orElseThrow(() -> new ResourceNotFoundException("Aircraft", segment.getAircraft().getId())));
            segment.setOriginAirport(airportRepository.findById(segment.getOriginAirport().getId()).orElseThrow(() -> new ResourceNotFoundException("Airport", segment.getOriginAirport().getId())));
            segment.setDestinationAirport(airportRepository.findById(segment.getDestinationAirport().getId()).orElseThrow(() -> new ResourceNotFoundException("Airport", segment.getDestinationAirport().getId())));
            if (AirportTime.durationMinutes(segment.getDepartureTime(), segment.getOriginAirport(), segment.getArrivalTime(), segment.getDestinationAirport()) <= 0) {
                throw new BusinessRuleException("Every segment arrival must be after its departure");
            }
            // A-15: a single leg lasts at most 20 hours; flight numbers are an airline designator plus a number (e.g. RO381, LH1234A).
            if (AirportTime.durationMinutes(segment.getDepartureTime(), segment.getOriginAirport(), segment.getArrivalTime(), segment.getDestinationAirport()) > MAX_SEGMENT_MINUTES) {
                throw new BusinessRuleException("A flight segment cannot last longer than 20 hours");
            }
            String number = segment.getFlightNumber().trim().toUpperCase(java.util.Locale.ROOT);
            if (!FLIGHT_NUMBER.matcher(number).matches()) {
                throw new BusinessRuleException("Use a flight number made of the airline code and 1-4 digits, e.g. RO381");
            }
            segment.setFlightNumber(number);
            if (!segment.getAircraft().getAirline().getId().equals(segment.getAirline().getId())) {
                throw new BusinessRuleException("Each segment aircraft must belong to its operating airline");
            }
            if (i > 0) {
                FlightSegment previous = segments.get(i - 1);
                if (!previous.getDestinationAirport().getId().equals(segment.getOriginAirport().getId())) {
                    throw new BusinessRuleException("The destination of each segment must match the next segment origin");
                }
                long layover = AirportTime.connectionMinutes(previous.getArrivalTime(), previous.getDestinationAirport(), segment.getDepartureTime());
                if (layover < 30 || layover > 1440) throw new BusinessRuleException("Layovers must be between 30 minutes and 24 hours");
            }
            segment.setFlight(flight);
        }
        FlightSegment first = segments.getFirst();
        FlightSegment last = segments.getLast();
        if (first.getOriginAirport().getId().equals(last.getDestinationAirport().getId())) {
            throw new BusinessRuleException("The itinerary origin and final destination must differ"); // A-06
        }
        flight.setAirline(first.getAirline()); flight.setAircraft(first.getAircraft());
        flight.setOriginAirport(first.getOriginAirport()); flight.setDestinationAirport(last.getDestinationAirport());
        flight.setFlightNumber(first.getFlightNumber()); flight.setDepartureTime(first.getDepartureTime());
        flight.setArrivalTime(last.getArrivalTime()); flight.setNumberOfStops(segments.size() - 1);
        flight.setItineraryComplete(true);
        // A-05 / DA-10: the UTC columns carry the real order of the times (the database checks them since V11).
        segments.forEach(FlightService::fillUtc);
        flight.setDepartureTimeUtc(first.getDepartureTimeUtc());
        flight.setArrivalTimeUtc(last.getArrivalTimeUtc());
    }

    private static void fillUtc(FlightSegment segment) {
        segment.setDepartureTimeUtc(java.time.LocalDateTime.ofInstant(
                AirportTime.toInstant(segment.getDepartureTime(), segment.getOriginAirport()), java.time.ZoneOffset.UTC));
        segment.setArrivalTimeUtc(java.time.LocalDateTime.ofInstant(
                AirportTime.toInstant(segment.getArrivalTime(), segment.getDestinationAirport()), java.time.ZoneOffset.UTC));
    }

    static final int MAX_SEGMENT_MINUTES = 20 * 60;
    static final java.util.regex.Pattern FLIGHT_NUMBER = java.util.regex.Pattern.compile("[A-Z0-9]{2,3}[0-9]{1,4}[A-Z]?");

    /**
     * A-15: an airline cannot use the same flight number for two different legs on the same local day.
     * The identical physical leg (same airports and departure) may appear in several itineraries, as in the seeded programmes.
     */
    private void requireUniqueFlightNumbers(Flight flight, Long flightId) {
        for (FlightSegment segment : flight.getSegments()) {
            java.time.LocalDateTime dayStart = segment.getDepartureTime().toLocalDate().atStartOfDay();
            if (flightSegmentRepository.existsFlightNumberConflict(segment.getAirline().getId(), segment.getFlightNumber(),
                    dayStart, dayStart.plusDays(1), flightId, segment.getOriginAirport().getId(),
                    segment.getDestinationAirport().getId(), segment.getDepartureTime())) {
                throw new BusinessRuleException("Flight number " + segment.getFlightNumber()
                        + " is already used by another flight of the airline on that day");
            }
        }
    }

    /** DA-5: cancelled and completed flights are final; only SCHEDULED and DELAYED flights can still change. */
    public static void requireOpen(Flight flight) {
        if (flight.getStatus() == FlightStatus.CANCELLED || flight.getStatus() == FlightStatus.COMPLETED) {
            throw new BusinessRuleException("Cancelled and completed flights cannot be changed");
        }
    }

    /** A-14: open and not yet departed (in the origin airport's time zone). */
    public static void requireOpenAndUpcoming(Flight flight) {
        requireOpen(flight);
        if (!AirportTime.toInstant(flight.getDepartureTime(), flight.getOriginAirport()).isAfter(java.time.Instant.now())) {
            throw new BusinessRuleException("This flight has already departed and can no longer be changed");
        }
    }

    /** A-04 (DA-3): a new or re-timed itinerary must depart in the future, in the origin airport's time zone. */
    private static void requireFutureDeparture(Flight flight) {
        if (!AirportTime.toInstant(flight.getDepartureTime(), flight.getOriginAirport()).isAfter(java.time.Instant.now())) {
            throw new BusinessRuleException("The departure must be in the future (local time at the origin airport)");
        }
    }

    private void initializeSegments(Flight flight) {
        flight.getSegments().forEach(segment -> {
            segment.getAirline().getName(); segment.getAircraft().getModel();
            segment.getOriginAirport().getIataCode(); segment.getDestinationAirport().getIataCode();
        });
    }

    private static boolean sameSegmentPlan(List<FlightSegment> left, List<FlightSegment> right) {
        if (left.size() != right.size()) return false;
        for (int i = 0; i < left.size(); i++) {
            FlightSegment a = left.get(i), b = right.get(i);
            if (!a.getAirline().getId().equals(b.getAirline().getId()) || !a.getAircraft().getId().equals(b.getAircraft().getId())
                    || !a.getOriginAirport().getId().equals(b.getOriginAirport().getId())
                    || !a.getDestinationAirport().getId().equals(b.getDestinationAirport().getId())
                    || !a.getFlightNumber().equals(b.getFlightNumber()) || !a.getDepartureTime().equals(b.getDepartureTime())
                    || !a.getArrivalTime().equals(b.getArrivalTime())) return false;
        }
        return true;
    }

    private static Predicate hasCabinOnEverySegment(Root<Flight> flight, jakarta.persistence.criteria.CriteriaQuery<?> query,
                                                     jakarta.persistence.criteria.CriteriaBuilder cb, CabinClass cabinClass) {
        Subquery<Long> missingSegment = query.subquery(Long.class);
        Root<FlightSegment> segment = missingSegment.from(FlightSegment.class);
        Subquery<Long> matchingSeat = missingSegment.subquery(Long.class);
        Root<AircraftSeat> seat = matchingSeat.from(AircraftSeat.class);
        matchingSeat.select(seat.get("id")).where(
                cb.equal(seat.get("aircraft").get("id"), segment.get("aircraft").get("id")),
                cb.equal(seat.get("cabinClass"), cabinClass));
        missingSegment.select(segment.get("id")).where(
                cb.equal(segment.get("flight").get("id"), flight.get("id")), cb.not(cb.exists(matchingSeat)));
        return cb.not(cb.exists(missingSegment));
    }
}
