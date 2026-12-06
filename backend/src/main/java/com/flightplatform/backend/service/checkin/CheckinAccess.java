package com.flightplatform.backend.service.checkin;

import com.flightplatform.backend.entity.*;
import com.flightplatform.backend.exception.InvalidOperationException;
import com.flightplatform.backend.exception.ResourceNotFoundException;
import com.flightplatform.backend.repository.*;
import com.flightplatform.backend.service.AddonCodes;
import com.flightplatform.backend.service.AirportTime;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;
import java.util.stream.Collectors;

/**
 * Shared check-in rules: locking order, the window of a direction, priority and the document rules (§4.1–§4.3, §8).
 * Lock order is always flight (itinerary) → booking → check-in session, like booking creation.
 */
@Component
@RequiredArgsConstructor
public class CheckinAccess {
    private final FlightRepository flightRepository;
    private final FlightSegmentRepository flightSegmentRepository;
    private final BookingRepository bookingRepository;
    private final PassengerRepository passengerRepository;
    private final BookingAddonRepository bookingAddonRepository;
    private final CheckinRepository checkinRepository;
    private final CheckinProperties properties;
    private final Clock clock;

    /** A locked check-in session with everything the write operations need. */
    public record Context(Checkin checkin, BookingFlight bookingFlight, Booking booking, Flight flight,
                          List<FlightSegment> segments, List<Passenger> passengers) { }

    public LocalDateTime now() { return LocalDateTime.now(clock); }
    public Instant instant() { return clock.instant(); }
    public CheckinProperties properties() { return properties; }

    public Checkin find(Long checkinId) {
        return checkinRepository.findById(checkinId).orElseThrow(() -> new ResourceNotFoundException("Check-in", checkinId));
    }

    /** Locks flight → booking → session without checking the session state (payment replays need that). */
    public Context lock(Long checkinId) {
        Checkin unlocked = find(checkinId);
        Long flightId = unlocked.getBookingFlight().getFlight().getId();
        Flight flight = flightRepository.findByIdForUpdate(flightId).orElseThrow(() -> new ResourceNotFoundException("Flight", flightId));
        Booking booking = bookingRepository.findByIdForUpdate(unlocked.getBooking().getId())
                .orElseThrow(() -> new ResourceNotFoundException("Booking", unlocked.getBooking().getId()));
        Checkin checkin = checkinRepository.findByIdForUpdate(checkinId).orElseThrow(() -> new ResourceNotFoundException("Check-in", checkinId));
        BookingFlight bookingFlight = checkin.getBookingFlight();
        return new Context(checkin, bookingFlight, booking, flight, segments(bookingFlight), passengers(booking.getId()));
    }

    /** Locks the session and requires it to be open for changes; every change renews the inactivity deadline. */
    public Context lockForWrite(Long checkinId) {
        Context context = lock(checkinId);
        requireWritable(context);
        return context;
    }

    public void requireWritable(Context context) {
        Checkin checkin = context.checkin();
        switch (checkin.getStatus()) {
            case COMPLETED -> throw conflict("ALREADY_CHECKED_IN", "Check-in has already been completed for this direction");
            case VOID -> throw conflict("CHECKIN_CLOSED", "Check-in is no longer available for this direction");
            case ABANDONED -> throw conflict("SESSION_EXPIRED", "This check-in session has ended; start check-in again");
            case IN_PROGRESS -> { }
        }
        if (!checkin.getExpiresAt().isAfter(now())) throw conflict("SESSION_EXPIRED", "This check-in session has expired; start check-in again");
        CheckinWindow.Result window = window(context.bookingFlight(), checkin);
        if (!window.open()) throw closed(window);
        checkin.setExpiresAt(now().plusMinutes(properties.sessionMinutes()));
    }

    public InvalidOperationException closed(CheckinWindow.Result window) {
        return switch (window.blockedReason()) {
            case CheckinWindow.NOT_OPEN_YET -> conflict("CHECKIN_NOT_OPEN", "Check-in is not open yet for this direction");
            case CheckinWindow.BOOKING_NOT_CONFIRMED -> conflict("BOOKING_NOT_CONFIRMED", "Check-in needs a confirmed, paid booking");
            case CheckinWindow.FLIGHT_NOT_OPERATING -> conflict("CHECKIN_CLOSED", "This flight is not operating");
            case CheckinWindow.ALREADY_CHECKED_IN -> conflict("ALREADY_CHECKED_IN", "Check-in has already been completed for this direction");
            default -> conflict("CHECKIN_CLOSED", "Check-in has closed for this direction");
        };
    }

    public static InvalidOperationException conflict(String code, String message) {
        return new InvalidOperationException("[" + code + "] " + message);
    }

    public static com.flightplatform.backend.exception.BusinessRuleException rule(String code, String message) {
        return new com.flightplatform.backend.exception.BusinessRuleException("[" + code + "] " + message);
    }

    // ---------- window

    public CheckinWindow.Result window(BookingFlight bookingFlight, Checkin checkin) {
        List<Passenger> passengers = passengers(bookingFlight.getBooking().getId());
        Set<Long> priority = priorityPassengerIds(bookingFlight.getId());
        boolean allPriority = !passengers.isEmpty() && passengers.stream().allMatch(p -> priority.contains(p.getId()));
        return CheckinWindow.evaluate(instant(), departure(bookingFlight), allPriority, bookingFlight.getBooking().getStatus(),
                bookingFlight.getFlight().getStatus(), checkin == null ? null : checkin.getStatus(), properties);
    }

    public Instant departure(BookingFlight bookingFlight) {
        FlightSegment first = segments(bookingFlight).getFirst();
        return AirportTime.toInstant(first.getDepartureTime(), first.getOriginAirport());
    }

    // ---------- data of a direction

    public List<FlightSegment> segments(BookingFlight bookingFlight) {
        List<FlightSegment> segments = flightSegmentRepository.findByFlight_IdOrderBySequenceNumberAsc(bookingFlight.getFlight().getId());
        if (segments.isEmpty()) throw new InvalidOperationException("This itinerary has no flight segments");
        return segments;
    }

    public List<Passenger> passengers(Long bookingId) {
        return passengerRepository.findByBooking_Id(bookingId).stream().sorted(Comparator.comparing(Passenger::getId)).toList();
    }

    /** Passengers who own Priority Boarding on this direction (bought at booking or paid at check-in). */
    public Set<Long> priorityPassengerIds(Long bookingFlightId) {
        return bookingAddonRepository.findByBookingFlight_Id(bookingFlightId).stream()
                .filter(line -> line.getPassenger() != null && AddonCodes.PRIORITY_BOARDING.equals(line.getAddon().getCode()))
                .map(line -> line.getPassenger().getId()).collect(Collectors.toSet());
    }

    // ---------- documents (§3.3, D-CI-10, D-CI-11)

    /** A segment is international when its countries differ or one of them is unknown. */
    public static boolean international(FlightSegment segment) {
        String origin = segment.getOriginAirport().getCountryCode(), destination = segment.getDestinationAirport().getCountryCode();
        return origin == null || destination == null || !origin.equalsIgnoreCase(destination);
    }

    public static boolean documentRequired(List<FlightSegment> segments) {
        return segments.stream().anyMatch(CheckinAccess::international);
    }

    /** NATIONAL_ID only when both ends of every segment are in the configured countries (EU/EEA + CH). */
    public boolean nationalIdAllowed(List<FlightSegment> segments) {
        Set<String> countries = properties.nationalIdCountrySet();
        return segments.stream().allMatch(segment -> inList(countries, segment.getOriginAirport()) && inList(countries, segment.getDestinationAirport()));
    }

    public List<String> allowedDocumentTypes(List<FlightSegment> segments) {
        if (!documentRequired(segments)) return List.of();
        return nationalIdAllowed(segments) ? List.of("PASSPORT", "NATIONAL_ID") : List.of("PASSPORT");
    }

    /** The document must still be valid on the local date of the last arrival of the direction. */
    public static LocalDate documentValidUntil(List<FlightSegment> segments) {
        return segments.getLast().getArrivalTime().toLocalDate();
    }

    private static boolean inList(Set<String> countries, Airport airport) {
        return airport.getCountryCode() != null && countries.contains(airport.getCountryCode().toUpperCase(Locale.ROOT));
    }
}
