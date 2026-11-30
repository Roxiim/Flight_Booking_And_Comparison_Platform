package com.flightplatform.backend.dto;

import com.flightplatform.backend.entity.FlightStatus;
import com.flightplatform.backend.entity.CabinClass;
import com.flightplatform.backend.entity.SeatCategory;
import com.flightplatform.backend.entity.SeatType;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import jakarta.validation.constraints.Positive;

public final class AirlineAdminDtos {
    private AirlineAdminDtos() { }

    public record Statistics(long totalFlights, long upcomingFlights, long activeFlights,
                             long cancelledFlights, long totalBookings, long passengerCount) { }

    public record Dashboard(AirlineDtos.Response airline, Statistics statistics,
                            List<FlightDtos.SummaryResponse> upcomingDepartures) { }

    public record FlightRequest(@NotEmpty @Size(max = 8) List<@Valid SegmentRequest> segments,
                                @NotNull @DecimalMin("0.00") BigDecimal basePrice,
                                @Pattern(regexp = "(?i)[a-z]{3}") String currency) { }

    public record SegmentRequest(@NotNull Long aircraftId, @NotNull Long originAirportId,
                                 @NotNull Long destinationAirportId,
                                 @NotBlank @Size(max = 20) String flightNumber,
                                 @NotNull LocalDateTime departureTime,
                                 @NotNull LocalDateTime arrivalTime) { }

    public record FlightList(List<FlightDtos.DetailsResponse> flights) { }

    public record AircraftRequest(@NotBlank @Size(max = 100) String model,
                                  @NotBlank @Size(max = 30) String registrationNumber,
                                  @NotNull @Positive Integer totalSeats,
                                  @Pattern(regexp = "[A-Z](,[A-Z])*", message = "Use aisle markers such as C or C,G") String aisleAfterColumns) { }

    public record AircraftSummary(AircraftDtos.Response aircraft, long configuredSeats,
                                  long associatedFlights) { }

    public record AircraftList(List<AircraftSummary> aircraft) { }

    public record AircraftDetails(AircraftDtos.Response aircraft, List<AircraftSeatDtos.Response> seats,
                                  long associatedFlights, Map<String, Long> categoryCounts) { }

    public record SeatRequest(@NotBlank @Size(max = 10) String seatNumber, @NotNull CabinClass cabinClass,
                              SeatType seatType, SeatCategory category,
                              @NotNull @DecimalMin("0.00") BigDecimal additionalPrice,
                              @NotNull @Positive Integer rowNumber,
                              @NotBlank @Pattern(regexp = "[A-Z]{1,3}") String seatColumn) { }

    public record FlightSeatConfiguration(Long flightId, Long segmentId, Long aircraftId,
                                          String aircraftModel, String aisleAfterColumns,
                                          List<FlightDtos.AirportSummary> route,
                                          List<AdminSeatStatus> seats) { }

    public record AdminSeatStatus(AircraftSeatDtos.Response seat, boolean available) { }
}
