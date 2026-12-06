package com.flightplatform.backend.service.checkin;

import com.flightplatform.backend.entity.BookingStatus;
import com.flightplatform.backend.entity.CheckinStatus;
import com.flightplatform.backend.entity.FlightStatus;

import java.time.Duration;
import java.time.Instant;

/**
 * §4.1: when the check-in of one direction is open. Pure function of the clock, the departure instant of the first
 * segment ({@code AirportTime.toInstant}) and the statuses, so it is tested without Spring.
 */
public final class CheckinWindow {
    private CheckinWindow() { }

    public enum State { NOT_OPEN, OPEN, IN_PROGRESS, COMPLETED, CLOSED, VOID }

    public static final String NOT_OPEN_YET = "NOT_OPEN_YET";
    public static final String CLOSED = "CLOSED";
    public static final String BOOKING_NOT_CONFIRMED = "BOOKING_NOT_CONFIRMED";
    public static final String FLIGHT_NOT_OPERATING = "FLIGHT_NOT_OPERATING";
    public static final String ALREADY_CHECKED_IN = "ALREADY_CHECKED_IN";

    public record Result(State state, String blockedReason, Instant opensAt, Instant closesAt, boolean priorityWindow) {
        /** A session may be started or continued. */
        public boolean open() { return state == State.OPEN || state == State.IN_PROGRESS; }
    }

    /**
     * @param allPriority every passenger of the direction already owns Priority Boarding: the early window applies
     * @param checkinStatus the session of the direction, or null if none was started
     */
    public static Result evaluate(Instant now, Instant departure, boolean allPriority, BookingStatus bookingStatus,
                                  FlightStatus flightStatus, CheckinStatus checkinStatus, CheckinProperties properties) {
        Duration before = allPriority ? Duration.ofDays(properties.priorityOpenDaysBeforeDeparture())
                : Duration.ofHours(properties.openHoursBeforeDeparture());
        Instant opens = departure.minus(before);
        Instant closes = departure.minus(Duration.ofMinutes(properties.closeMinutesBeforeDeparture()));
        if (checkinStatus == CheckinStatus.COMPLETED) return new Result(State.COMPLETED, ALREADY_CHECKED_IN, opens, closes, allPriority);
        if (checkinStatus == CheckinStatus.VOID) return new Result(State.VOID, FLIGHT_NOT_OPERATING, opens, closes, allPriority);
        if (bookingStatus != BookingStatus.CONFIRMED) return new Result(State.CLOSED, BOOKING_NOT_CONFIRMED, opens, closes, allPriority);
        if (flightStatus != FlightStatus.SCHEDULED && flightStatus != FlightStatus.DELAYED) {
            return new Result(State.CLOSED, FLIGHT_NOT_OPERATING, opens, closes, allPriority);
        }
        if (now.isBefore(opens)) return new Result(State.NOT_OPEN, NOT_OPEN_YET, opens, closes, allPriority);
        if (!now.isBefore(closes)) return new Result(State.CLOSED, CLOSED, opens, closes, allPriority);
        return new Result(checkinStatus == CheckinStatus.IN_PROGRESS ? State.IN_PROGRESS : State.OPEN, null, opens, closes, allPriority);
    }
}
