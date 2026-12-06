package com.flightplatform.backend.service.checkin;

import com.flightplatform.backend.entity.BookingStatus;
import com.flightplatform.backend.entity.CheckinStatus;
import com.flightplatform.backend.entity.FlightStatus;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;

import static org.junit.jupiter.api.Assertions.*;

/** Check-in phase 2, §4.1: the window of one direction, as a pure function of the clock. */
class CheckinWindowTest {
    private static final CheckinProperties PROPS = CheckinProperties.defaults();
    private static final Instant DEPARTURE = Instant.parse("2030-06-10T08:00:00Z");

    private static CheckinWindow.Result at(Instant now, boolean allPriority) {
        return CheckinWindow.evaluate(now, DEPARTURE, allPriority, BookingStatus.CONFIRMED, FlightStatus.SCHEDULED, null, PROPS);
    }

    @Test
    void theNormalWindowOpens24HoursBeforeAndClosesOneHourBeforeDeparture() {
        assertEquals(CheckinWindow.State.NOT_OPEN, at(DEPARTURE.minus(Duration.ofHours(24)).minusSeconds(1), false).state());
        assertEquals("NOT_OPEN_YET", at(DEPARTURE.minus(Duration.ofHours(25)), false).blockedReason());
        assertEquals(CheckinWindow.State.OPEN, at(DEPARTURE.minus(Duration.ofHours(24)), false).state());
        assertEquals(CheckinWindow.State.OPEN, at(DEPARTURE.minus(Duration.ofMinutes(61)), false).state());
        CheckinWindow.Result closed = at(DEPARTURE.minus(Duration.ofMinutes(60)), false);
        assertEquals(CheckinWindow.State.CLOSED, closed.state());
        assertEquals("CLOSED", closed.blockedReason());
        assertEquals(DEPARTURE.minus(Duration.ofHours(24)), closed.opensAt());
        assertEquals(DEPARTURE.minus(Duration.ofMinutes(60)), closed.closesAt());
        assertFalse(closed.priorityWindow());
    }

    @Test
    void theEarlyWindowOpens30DaysBeforeOnlyWhenEveryPassengerHasPriority() {
        Instant tenDaysBefore = DEPARTURE.minus(Duration.ofDays(10));
        assertEquals(CheckinWindow.State.OPEN, at(tenDaysBefore, true).state());
        assertTrue(at(tenDaysBefore, true).priorityWindow());
        assertEquals(CheckinWindow.State.NOT_OPEN, at(tenDaysBefore, false).state());
        assertEquals(CheckinWindow.State.NOT_OPEN, at(DEPARTURE.minus(Duration.ofDays(30)).minusSeconds(1), true).state());
        assertEquals(CheckinWindow.State.OPEN, at(DEPARTURE.minus(Duration.ofDays(30)), true).state());
    }

    @Test
    void aStartedSessionIsInProgressAndAFinishedOneIsCompletedEvenAfterTheWindow() {
        Instant open = DEPARTURE.minus(Duration.ofHours(3));
        assertEquals(CheckinWindow.State.IN_PROGRESS, CheckinWindow.evaluate(open, DEPARTURE, false, BookingStatus.CONFIRMED,
                FlightStatus.SCHEDULED, CheckinStatus.IN_PROGRESS, PROPS).state());
        assertEquals(CheckinWindow.State.OPEN, CheckinWindow.evaluate(open, DEPARTURE, false, BookingStatus.CONFIRMED,
                FlightStatus.SCHEDULED, CheckinStatus.ABANDONED, PROPS).state());
        CheckinWindow.Result done = CheckinWindow.evaluate(DEPARTURE.plus(Duration.ofHours(1)), DEPARTURE, false, BookingStatus.CONFIRMED,
                FlightStatus.SCHEDULED, CheckinStatus.COMPLETED, PROPS);
        assertEquals(CheckinWindow.State.COMPLETED, done.state());
        assertEquals("ALREADY_CHECKED_IN", done.blockedReason());
        assertEquals(CheckinWindow.State.VOID, CheckinWindow.evaluate(open, DEPARTURE, false, BookingStatus.CANCELLED,
                FlightStatus.CANCELLED, CheckinStatus.VOID, PROPS).state());
    }

    @Test
    void anUnpaidBookingOrAFlightThatDoesNotOperateHasNoWindow() {
        Instant open = DEPARTURE.minus(Duration.ofHours(3));
        CheckinWindow.Result pending = CheckinWindow.evaluate(open, DEPARTURE, false, BookingStatus.PENDING, FlightStatus.SCHEDULED, null, PROPS);
        assertEquals(CheckinWindow.State.CLOSED, pending.state());
        assertEquals("BOOKING_NOT_CONFIRMED", pending.blockedReason());
        CheckinWindow.Result cancelled = CheckinWindow.evaluate(open, DEPARTURE, false, BookingStatus.CONFIRMED, FlightStatus.CANCELLED, null, PROPS);
        assertEquals("FLIGHT_NOT_OPERATING", cancelled.blockedReason());
        // A delayed flight keeps its scheduled times, so the window does not move.
        assertEquals(CheckinWindow.State.OPEN, CheckinWindow.evaluate(open, DEPARTURE, false, BookingStatus.CONFIRMED,
                FlightStatus.DELAYED, null, PROPS).state());
    }

    @Test
    void theWindowIsMeasuredOnInstantsAcrossDaylightSavingChanges() {
        // Bucharest springs forward on 2030-03-31 at 03:00 local: 24 h before 10:00 local is 09:00 local the day before.
        ZoneId bucharest = ZoneId.of("Europe/Bucharest");
        Instant departure = LocalDateTime.parse("2030-03-31T10:00:00").atZone(bucharest).toInstant();
        Instant opens = CheckinWindow.evaluate(departure, departure, false, BookingStatus.CONFIRMED, FlightStatus.SCHEDULED, null, PROPS).opensAt();
        assertEquals(LocalDateTime.parse("2030-03-30T09:00:00"), LocalDateTime.ofInstant(opens, bucharest));
        // ...and falls back on 2030-10-27 at 04:00 local: 24 h before 10:00 local is 11:00 local the day before.
        Instant autumn = LocalDateTime.parse("2030-10-27T10:00:00").atZone(bucharest).toInstant();
        Instant autumnOpens = CheckinWindow.evaluate(autumn, autumn, false, BookingStatus.CONFIRMED, FlightStatus.SCHEDULED, null, PROPS).opensAt();
        assertEquals(LocalDateTime.parse("2030-10-26T11:00:00"), LocalDateTime.ofInstant(autumnOpens, bucharest));
    }
}
