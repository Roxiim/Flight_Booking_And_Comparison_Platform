package com.flightplatform.backend.dto;

import com.flightplatform.backend.entity.ScheduleRecurrenceType;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;
import java.util.Set;

/** M-3 (D12): recurring schedules managed by the airline admin. The airline always comes from the token. */
public final class ScheduleDtos {
    private ScheduleDtos() { }

    /**
     * A schedule as the admin edits it. The connecting leg (optional) is always operated by the admin's own airline.
     * Route and flight numbers are fixed after creation; {@code version} is required when updating.
     */
    public record Request(@NotNull Long aircraftId,
                          @NotNull Long originAirportId,
                          @NotNull Long destinationAirportId,
                          @NotBlank @Size(max = 20) String flightNumber,
                          Long connectionAirportId,
                          Long connectionAircraftId,
                          @Size(max = 20) String connectionFlightNumber,
                          @NotNull LocalTime departureTime,
                          @NotNull Integer firstLegDurationMinutes,
                          Integer layoverMinutes,
                          Integer secondLegDurationMinutes,
                          @NotNull ScheduleRecurrenceType recurrenceType,
                          Set<DayOfWeek> operatingDays,
                          Integer recurrenceIntervalDays,
                          @NotNull LocalDate effectiveStartDate,
                          @NotNull LocalDate effectiveEndDate,
                          @NotNull @DecimalMin(value = "0.00", inclusive = false) @Digits(integer = 8, fraction = 2) BigDecimal baseFarePrice,
                          @Pattern(regexp = "(?i)[a-z]{3}") String currency,
                          @NotNull @DecimalMin("0.00") @DecimalMax("50.00") @Digits(integer = 2, fraction = 2) BigDecimal priceVariationPercent,
                          boolean refundAllowed,
                          Long version) { }

    public enum Action { SAVE, ACTIVATE, DEACTIVATE }

    /** Impact preview: scheduleId null = a new schedule; schedule is required for SAVE. */
    public record PreviewRequest(Long scheduleId, @NotNull Action action, @Valid Request schedule) { }

    public record AirportRef(Long id, String iataCode, String city, String timezone) { }

    public record AircraftRef(Long id, String model, String registrationNumber) { }

    public record Response(Long id, String flightNumber, String connectionFlightNumber,
                           AircraftRef aircraft, AircraftRef connectionAircraft,
                           AirportRef origin, AirportRef connection, AirportRef destination,
                           LocalTime departureTime, int firstLegDurationMinutes, int layoverMinutes,
                           int secondLegDurationMinutes, int totalDurationMinutes,
                           ScheduleRecurrenceType recurrenceType, List<DayOfWeek> operatingDays, Integer recurrenceIntervalDays,
                           LocalDate effectiveStartDate, LocalDate effectiveEndDate, boolean active,
                           BigDecimal baseFarePrice, String currency, BigDecimal priceVariationPercent, boolean refundAllowed,
                           long version, String createdBy, LocalDateTime updatedAt,
                           long upcomingFlights, long bookedFlights, boolean editable, String readOnlyReason) { }

    public record Detail(Response schedule, List<LocalDate> nextDates) { }

    /** What a change does to the schedule's future flights. */
    public record Impact(int created, int updated, int removed, int kept, int unchanged, List<LocalDate> nextDates) { }

    public record Result(Detail schedule, Impact impact) { }
}
