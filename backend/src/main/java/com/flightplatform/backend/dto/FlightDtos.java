package com.flightplatform.backend.dto;

import com.flightplatform.backend.entity.FlightStatus;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Positive;
import java.time.LocalDateTime;
import java.util.List;

public final class FlightDtos {
    private FlightDtos() { }
    public record Request(Long airlineId, Long aircraftId,
                         Long originAirportId, Long destinationAirportId,
                         @Size(max = 20) String flightNumber,
                         LocalDateTime departureTime, LocalDateTime arrivalTime,
                         @PositiveOrZero Integer numberOfStops, FlightStatus status,
                         List<@Valid SegmentRequest> segments) { }
    public record SegmentRequest(@NotNull @Positive Integer sequenceNumber,
                                 @NotNull Long airlineId, @NotNull Long aircraftId,
                                 @NotNull Long originAirportId, @NotNull Long destinationAirportId,
                                 @NotBlank @Size(max = 20) String flightNumber,
                                 @NotNull LocalDateTime departureTime, @NotNull LocalDateTime arrivalTime) { }
    public record SegmentResponse(Long id, Integer sequenceNumber, Long airlineId, String airlineName,
                                  Long aircraftId, String aircraftModel, String flightNumber,
                                  AirportSummary origin, AirportSummary destination,
                                  LocalDateTime departureTime, LocalDateTime arrivalTime,
                                  long durationMinutes, Long layoverAfterMinutes) { }
    public record AirportSummary(Long id, String name, String iataCode, String city, String country) { }
    public record SummaryResponse(Long id, Long airlineId, String airlineName, Long aircraftId,
                                  String aircraftModel, String flightNumber,
                                  AirportSummary origin, AirportSummary destination,
                                  LocalDateTime departureTime, LocalDateTime arrivalTime,
                                  Integer numberOfStops, FlightStatus status,
                                  boolean itineraryComplete, long totalDurationMinutes,
                                  List<SegmentResponse> segments, List<FlightFareDtos.Response> fares,
                                  boolean scheduleGenerated) { }
    public record DetailsResponse(Long id, Long airlineId, String airlineName, Long aircraftId,
                                  String aircraftModel, String flightNumber,
                                  AirportSummary origin, AirportSummary destination,
                                  LocalDateTime departureTime, LocalDateTime arrivalTime,
                                  Integer numberOfStops, FlightStatus status,
                                  boolean itineraryComplete, long totalDurationMinutes,
                                  List<SegmentResponse> segments, List<FlightFareDtos.Response> fares,
                                  List<ServiceDtos.Response> services,
                                  boolean scheduleGenerated) { }
    public record SearchResponse(PageResponse<SummaryResponse> outbound,
                                 PageResponse<SummaryResponse> returnFlights) { }
}
