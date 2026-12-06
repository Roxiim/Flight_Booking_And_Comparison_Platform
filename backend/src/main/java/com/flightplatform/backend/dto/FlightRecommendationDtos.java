package com.flightplatform.backend.dto;

import com.flightplatform.backend.entity.CabinClass;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.FutureOrPresent;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

public final class FlightRecommendationDtos {
    private FlightRecommendationDtos() { }

    public enum Priority { BEST_OVERALL, CHEAPEST, FASTEST, FEWEST_STOPS, CHECKED_BAGGAGE, CUSTOM }
    public enum BaggagePreference { ANY, CHECKED_BAG_INCLUDED }
    public enum Category { BEST_OVERALL, CHEAPEST, FASTEST, BEST_MATCH, FEWEST_STOPS, CHECKED_BAGGAGE_INCLUDED }
    public enum ExplanationSource { JAVA, LLM_ASSISTED }

    public record Request(
            @NotBlank @Pattern(regexp = "(?i)[A-Z]{3}") String origin,
            @NotBlank @Pattern(regexp = "(?i)[A-Z]{3}") String destination,
            @NotNull @FutureOrPresent LocalDate departureDate,
            @Min(1) @Max(9) Integer passengers,
            CabinClass cabinClass,
            @Positive BigDecimal maxBudget,
            @Positive Long maxDurationMinutes,
            @Min(0) Integer maxStops,
            // Accepted for request compatibility; recommendation ranking always compares all airlines.
            @Size(max = 20) List<@NotNull @Positive Long> preferredAirlineIds,
            BaggagePreference baggagePreference,
            Priority priority,
            @Valid Weights weights,
            @Min(1) @Max(10) Integer maxResults,
            @DecimalMin("0.0") BigDecimal minPrice,
            Long minDurationMinutes,
            Long airlineId,
            FlightSearchDtos.TimeRange departureTimeRange,
            FlightSearchDtos.TimeRange arrivalTimeRange,
            Long maxLayoverMinutes,
            FlightSearchDtos.StopCategory stops) { }

    public record Weights(
            @DecimalMin("0.0") Double price,
            @DecimalMin("0.0") Double duration,
            @DecimalMin("0.0") Double stops,
            @DecimalMin("0.0") Double baggage) { }

    public record AppliedWeights(double price, double duration, double stops, double baggage) { }
    public record NormalizedCriteria(double price, double duration, double stops, double baggage) { }
    public record FareSelection(FlightSearchDtos.FareOption fare) { }
    public record Explanation(String text, ExplanationSource source) { }
    public record Recommendation(Long itineraryId, int rank, double score, List<Category> categories,
                                 FlightSearchDtos.ItineraryResponse flight, FareSelection selectedFare,
                                 NormalizedCriteria normalizedCriteria, Explanation explanation) { }
    public record Response(String origin, String destination, LocalDate departureDate, int passengers,
                           Priority priority, AppliedWeights appliedWeights,
                           String scoringFormula, List<Recommendation> recommendations) { }

    /** Minimal facts sent to the explanation provider; contains no account, passenger, booking, or token data. */
    public record ExplanationFact(Long itineraryId, int rank, List<Category> categories,
                                  String airline, BigDecimal pricePerPassenger, String currency,
                                  long durationMinutes, int stops, boolean checkedBaggageIncluded,
                                  String departureTime, String arrivalTime, List<Long> layoverMinutes) { }
}
