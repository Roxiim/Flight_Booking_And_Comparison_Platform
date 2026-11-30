package com.flightplatform.backend.dto;

import com.flightplatform.backend.entity.CabinClass;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

public final class FlightSearchDtos {
    private FlightSearchDtos() { }

    public enum SortBy { CHEAPEST, MOST_EXPENSIVE, SHORTEST_DURATION, EARLIEST_DEPARTURE, EARLIEST_ARRIVAL, FEWEST_STOPS }
    public enum TimeRange { MORNING, AFTERNOON, EVENING, NIGHT }
    public enum StopCategory { DIRECT, ONE_STOP, TWO_OR_MORE }

    public record Criteria(String origin, String destination, java.time.LocalDate departureDate,
                           java.time.LocalDate returnDate, Integer passengers, CabinClass cabinClass,
                           BigDecimal minPrice, BigDecimal maxPrice, Long minDurationMinutes,
                           Long maxDurationMinutes, Integer numberOfStops, StopCategory stops,
                           Long airlineId, TimeRange departureTimeRange, TimeRange arrivalTimeRange,
                           Long maxLayoverMinutes, Boolean baggageIncluded, SortBy sortBy,
                           Integer page, Integer size) { }

    public record SearchResponse(PageResponse<ItineraryResponse> outbound,
                                 PageResponse<ItineraryResponse> returnFlights,
                                 SearchFacets facets, Recommendations recommendations) { }

    public record SearchFacets(List<AirlineSummary> airlines, List<Integer> stops,
                               List<CabinClass> cabinClasses, boolean baggageIncludedAvailable) { }
    public record Recommendations(ItineraryResponse cheapest, ItineraryResponse shortest,
                                  ItineraryResponse bestValue, String bestValueFormula) { }

    public record ItineraryResponse(Long itineraryId, AirlineSummary airline, String airlineLogoUrl,
                                    AirportSummary origin, AirportSummary destination,
                                    LocalDateTime departureTime, LocalDateTime arrivalTime,
                                    long totalDurationMinutes, int numberOfStops, String status,
                                    List<SegmentResponse> segments, List<LayoverResponse> layovers,
                                    List<FareOption> fares, BigDecimal lowestPricePerPassenger,
                                    BigDecimal lowestTotalPrice, String currency, int passengerCount,
                                    int availableSeats, List<CabinAvailability> cabinAvailability) { }

    public record AirlineSummary(Long id, String name, String code) { }
    public record AirportSummary(Long id, String name, String iataCode, String city, String country) { }
    public record SegmentResponse(Long id, int sequenceNumber, AirlineSummary airline,
                                  Long aircraftId, String aircraftModel, String flightNumber,
                                  AirportSummary origin, AirportSummary destination,
                                  LocalDateTime departureTime, LocalDateTime arrivalTime,
                                  long durationMinutes, List<ServiceDtos.Response> services) {
        public SegmentResponse(Long id, int sequenceNumber, AirlineSummary airline, Long aircraftId,
                               String aircraftModel, String flightNumber, AirportSummary origin,
                               AirportSummary destination, LocalDateTime departureTime,
                               LocalDateTime arrivalTime, long durationMinutes) {
            this(id, sequenceNumber, airline, aircraftId, aircraftModel, flightNumber, origin,
                    destination, departureTime, arrivalTime, durationMinutes, List.of());
        }
    }
    public record LayoverResponse(AirportSummary airport, LocalDateTime arrivalTime,
                                  LocalDateTime departureTime, long durationMinutes) { }
    public record FareOption(Long fareId, String fareName, BigDecimal pricePerPassenger,
                             BigDecimal totalPrice, String currency, CabinClass cabinClass,
                             Boolean personalItemIncluded, Boolean cabinBagIncluded,
                             Integer checkedBagsIncluded, BigDecimal checkedBagWeightKg,
                             Boolean changesAllowed, Boolean refundAllowed,
                             List<ServiceDtos.Response> includedServices,
                             Integer personalItemLengthCm, Integer personalItemWidthCm, Integer personalItemHeightCm) {
        public FareOption(Long fareId, String fareName, BigDecimal pricePerPassenger, BigDecimal totalPrice,
                          String currency, CabinClass cabinClass, Boolean personalItemIncluded, Boolean cabinBagIncluded,
                          Integer checkedBagsIncluded, BigDecimal checkedBagWeightKg, Boolean changesAllowed,
                          Boolean refundAllowed, List<ServiceDtos.Response> includedServices) {
            this(fareId, fareName, pricePerPassenger, totalPrice, currency, cabinClass, personalItemIncluded,
                    cabinBagIncluded, checkedBagsIncluded, checkedBagWeightKg, changesAllowed, refundAllowed,
                    includedServices, 40, 30, 20);
        }
    }
    public record CabinAvailability(CabinClass cabinClass, int availableSeats) { }
    public record ComparisonResponse(List<ItineraryResponse> itineraries,
                                    String comparisonBasis) { }
}
