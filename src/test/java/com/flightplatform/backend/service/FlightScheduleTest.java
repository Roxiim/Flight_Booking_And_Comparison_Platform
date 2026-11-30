package com.flightplatform.backend.service;

import com.flightplatform.backend.entity.FlightSchedule;
import com.flightplatform.backend.entity.ScheduleRecurrenceType;
import org.junit.jupiter.api.Test;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.Set;
import static org.junit.jupiter.api.Assertions.*;

class FlightScheduleTest {
    @Test void weeklySchedulesOperateOnlyOnConfiguredDays() {
        FlightSchedule schedule = schedule(ScheduleRecurrenceType.WEEKLY, LocalDate.of(2026, 11, 23));
        schedule.setOperatingDays(Set.of(DayOfWeek.MONDAY, DayOfWeek.THURSDAY));
        assertTrue(schedule.operatesOn(LocalDate.of(2026, 11, 23)));
        assertFalse(schedule.operatesOn(LocalDate.of(2026, 11, 24)));
        assertTrue(schedule.operatesOn(LocalDate.of(2026, 11, 26)));
    }

    @Test void intervalSchedulesUseEffectiveStartAsStableAnchor() {
        LocalDate start = LocalDate.of(2026, 11, 23);
        FlightSchedule schedule = schedule(ScheduleRecurrenceType.INTERVAL, start);
        schedule.setRecurrenceIntervalDays(3);
        assertTrue(schedule.operatesOn(start));
        assertFalse(schedule.operatesOn(start.plusDays(2)));
        assertTrue(schedule.operatesOn(start.plusDays(3)));
    }

    @Test void inactiveAndOutOfRangeSchedulesDoNotOperate() {
        FlightSchedule schedule = schedule(ScheduleRecurrenceType.DAILY, LocalDate.of(2026, 11, 23));
        schedule.setEffectiveEndDate(LocalDate.of(2026, 11, 24));
        assertFalse(schedule.operatesOn(LocalDate.of(2026, 11, 22)));
        assertTrue(schedule.operatesOn(LocalDate.of(2026, 11, 24)));
        assertFalse(schedule.operatesOn(LocalDate.of(2026, 11, 25)));
        schedule.setActive(false);
        assertFalse(schedule.operatesOn(LocalDate.of(2026, 11, 23)));
    }

    private static FlightSchedule schedule(ScheduleRecurrenceType type, LocalDate start) {
        FlightSchedule schedule = new FlightSchedule();
        schedule.setActive(true);
        schedule.setRecurrenceType(type);
        schedule.setEffectiveStartDate(start);
        return schedule;
    }
}
