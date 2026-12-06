package com.flightplatform.backend.entity;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import java.math.BigDecimal;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.HashSet;
import java.util.Set;

@Entity
@Table(name = "flight_schedules", indexes = {
        @Index(name = "idx_flight_schedules_active", columnList = "active,effective_start_date,effective_end_date"),
        @Index(name = "idx_flight_schedules_route", columnList = "origin_airport_id,destination_airport_id,active")})
@Getter @Setter @NoArgsConstructor
public class FlightSchedule {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false) @JoinColumn(name = "airline_id", nullable = false)
    private Airline airline;
    @ManyToOne(fetch = FetchType.LAZY, optional = false) @JoinColumn(name = "aircraft_id", nullable = false)
    private Aircraft aircraft;
    @ManyToOne(fetch = FetchType.LAZY, optional = false) @JoinColumn(name = "origin_airport_id", nullable = false)
    private Airport originAirport;
    @ManyToOne(fetch = FetchType.LAZY, optional = false) @JoinColumn(name = "destination_airport_id", nullable = false)
    private Airport destinationAirport;
    @ManyToOne(fetch = FetchType.LAZY) @JoinColumn(name = "connection_airport_id")
    private Airport connectionAirport;
    @ManyToOne(fetch = FetchType.LAZY) @JoinColumn(name = "connection_airline_id")
    private Airline connectionAirline;
    @ManyToOne(fetch = FetchType.LAZY) @JoinColumn(name = "connection_aircraft_id")
    private Aircraft connectionAircraft;

    @Column(name = "flight_number", nullable = false, length = 20)
    private String flightNumber;
    @Column(name = "connection_flight_number", length = 20)
    private String connectionFlightNumber;
    @Column(name = "departure_time", nullable = false)
    private LocalTime departureTime;
    @Column(name = "first_leg_duration_minutes", nullable = false)
    private int firstLegDurationMinutes;
    @Column(name = "layover_minutes", nullable = false)
    private int layoverMinutes;
    @Column(name = "second_leg_duration_minutes", nullable = false)
    private int secondLegDurationMinutes;

    @Enumerated(EnumType.STRING) @Column(name = "recurrence_type", nullable = false)
    private ScheduleRecurrenceType recurrenceType;
    @Column(name = "recurrence_interval_days")
    private Integer recurrenceIntervalDays;
    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(name = "flight_schedule_days", joinColumns = @JoinColumn(name = "schedule_id"))
    @Enumerated(EnumType.STRING) @Column(name = "day_of_week", nullable = false, length = 9)
    private Set<DayOfWeek> operatingDays = new HashSet<>();
    @Column(name = "effective_start_date", nullable = false)
    private LocalDate effectiveStartDate;
    @Column(name = "effective_end_date")
    private LocalDate effectiveEndDate;
    @Column(nullable = false)
    private boolean active = true;
    @Column(name = "base_fare_price", nullable = false, precision = 10, scale = 2)
    private BigDecimal baseFarePrice;
    @Column(nullable = false, length = 3)
    private String currency = "EUR";
    @Column(name = "price_variation_percent", nullable = false, precision = 5, scale = 2)
    private BigDecimal priceVariationPercent = new BigDecimal("20.00");
    /** C-16: base tickets generated from this schedule are refundable (migration V10). */
    @Column(name = "refund_allowed", nullable = false)
    private boolean refundAllowed;
    @Column(name = "schedule_key", nullable = false, unique = true, length = 80)
    private String scheduleKey;
    /** M-3 (V12): the airline admin who created the schedule; null for seeded schedules. */
    @ManyToOne(fetch = FetchType.LAZY) @JoinColumn(name = "created_by_user_id")
    private User createdBy;
    @Column(name = "created_at", insertable = false, updatable = false)
    private java.time.LocalDateTime createdAt;
    @Column(name = "updated_at")
    private java.time.LocalDateTime updatedAt;
    /** M-3 (V12): optimistic lock, two admins cannot overwrite each other's edit. */
    @Version @Column(nullable = false)
    private long version;

    @PrePersist @PreUpdate
    void touch() { updatedAt = java.time.LocalDateTime.now(); }

    public boolean operatesOn(LocalDate date) {
        if (!active || date.isBefore(effectiveStartDate) || (effectiveEndDate != null && date.isAfter(effectiveEndDate))) return false;
        return switch (recurrenceType) {
            case DAILY -> true;
            case WEEKLY -> operatingDays.contains(date.getDayOfWeek());
            case INTERVAL -> recurrenceIntervalDays != null && recurrenceIntervalDays > 0
                    && (java.time.temporal.ChronoUnit.DAYS.between(effectiveStartDate, date) % recurrenceIntervalDays == 0);
        };
    }

    public int totalDurationMinutes() {
        return firstLegDurationMinutes + (connectionAirport == null ? 0 : layoverMinutes + secondLegDurationMinutes);
    }
}
