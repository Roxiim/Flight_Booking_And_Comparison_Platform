package com.flightplatform.backend.service;

import com.flightplatform.backend.dto.FlightRecommendationDtos;
import com.flightplatform.backend.dto.FlightRecommendationDtos.*;
import com.flightplatform.backend.dto.FlightSearchDtos;
import com.flightplatform.backend.dto.FlightSearchDtos.FareOption;
import com.flightplatform.backend.dto.FlightSearchDtos.ItineraryResponse;
import com.flightplatform.backend.exception.BusinessRuleException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class FlightRecommendationService {
    private static final String FORMULA = "score = wPrice×normPrice + wDuration×normDuration + wStops×normStops + wBaggage×normBaggage; each dimension is min-max normalized to [0,1], lower score is better. Ties: preferred airline, price, duration, stops, departure time, itinerary ID.";
    private static final AppliedWeights DEFAULT_WEIGHTS = new AppliedWeights(0.40, 0.30, 0.20, 0.10);
    private static final int LLM_BATCH_LIMIT = 5;

    private final FlightSearchService searchService;
    private final LlmRecommendationExplanationService explanationService;

    public Response recommend(Request request) {
        validate(request);
        int passengers = request.passengers() == null ? 1 : request.passengers();
        Priority priority = effectivePriority(request);
        AppliedWeights weights = resolveWeights(request, priority);
        BaggagePreference baggagePreference = request.baggagePreference() == null
                ? (priority == Priority.CHECKED_BAGGAGE ? BaggagePreference.CHECKED_BAG_INCLUDED : BaggagePreference.ANY)
                : request.baggagePreference();
        FlightSearchDtos.Criteria criteria = new FlightSearchDtos.Criteria(request.origin(), request.destination(),
                request.departureDate(), null, passengers, request.cabinClass(), request.minPrice(), request.maxBudget(),
                request.minDurationMinutes(), request.maxDurationMinutes(), null, request.stops(), request.airlineId(),
                request.departureTimeRange(), request.arrivalTimeRange(), request.maxLayoverMinutes(),
                baggagePreference == BaggagePreference.CHECKED_BAG_INCLUDED ? true : null,
                FlightSearchDtos.SortBy.EARLIEST_DEPARTURE, 0, 100);
        List<ItineraryResponse> eligible = searchService.searchAll(criteria).stream()
                .filter(itinerary -> request.maxStops() == null || itinerary.numberOfStops() <= request.maxStops()).toList();
        Set<String> currencies = eligible.stream().flatMap(itinerary -> itinerary.fares().stream())
                .map(FareOption::currency).filter(Objects::nonNull).map(value -> value.toUpperCase(Locale.ROOT)).collect(Collectors.toSet());
        if (currencies.size() > 1) throw new BusinessRuleException("Recommendations require fares in one currency; currency conversion is not available");
        List<Work> candidates = eligible.stream()
                .map(itinerary -> selectFare(itinerary, baggagePreference, request.maxBudget()))
                .filter(Objects::nonNull)
                .map(pair -> new Work(pair.itinerary(), pair.fare()))
                .toList();
        if (candidates.isEmpty()) {
            return new Response(request.origin().toUpperCase(Locale.ROOT), request.destination().toUpperCase(Locale.ROOT),
                    request.departureDate(), passengers, priority, weights, FORMULA, List.of());
        }

        List<Work> normalized = normalize(candidates);
        Comparator<Work> rankComparator = Comparator.comparingDouble((Work w) -> weightedScore(w, weights))
                .thenComparing(w -> w.fare().pricePerPassenger())
                .thenComparingLong(w -> w.itinerary().totalDurationMinutes())
                .thenComparingInt(w -> w.itinerary().numberOfStops())
                .thenComparing(w -> w.itinerary().departureTime())
                .thenComparing(w -> w.itinerary().itineraryId());
        List<Work> ranked = normalized.stream().sorted(rankComparator).toList();
        Map<Long, EnumSet<Category>> categories = categoryLeaders(ranked, weights);
        Work overall = normalized.stream().min(Comparator.comparingDouble((Work w) -> weightedScore(w, DEFAULT_WEIGHTS))
                .thenComparing(w -> w.fare().pricePerPassenger())
                .thenComparingLong(w -> w.itinerary().totalDurationMinutes())
                .thenComparingInt(w -> w.itinerary().numberOfStops())
                .thenComparing(w -> w.itinerary().departureTime())
                .thenComparing(w -> w.itinerary().itineraryId())).orElseThrow();
        addCategory(categories, overall, Category.BEST_OVERALL);
        addCategory(categories, ranked.getFirst(), Category.BEST_MATCH);
        int maxResults = request.maxResults() == null ? 5 : request.maxResults();
        List<Work> selected = selectUnique(ranked, categories, maxResults);

        List<ExplanationFact> facts = selected.stream().limit(LLM_BATCH_LIMIT)
                .map(work -> explanationFact(work, categories.get(work.itinerary().itineraryId()), selected.indexOf(work) + 1))
                .toList();
        Map<Long, LlmRecommendationExplanationService.ReasonSelection> aiReasons = explanationService.selectReasons(facts);
        List<Recommendation> recommendations = selected.stream().map(work -> {
            Long id = work.itinerary().itineraryId();
            var reasons = aiReasons.get(id);
            List<LlmRecommendationExplanationService.ReasonCode> validatedReasons = reasons == null ? List.of()
                    : reasons.codes().stream().filter(code -> isFactValid(code, work, ranked)).distinct().toList();
            boolean hasAiReason = !validatedReasons.isEmpty();
            String explanation = hasAiReason
                    ? explanationText(work, categories.get(id), validatedReasons, ranked)
                    : deterministicExplanation(work, categories.get(id), ranked);
            int rank = selected.indexOf(work) + 1;
            return new Recommendation(id, rank, round(weightedScore(work, weights)),
                    categories.getOrDefault(id, EnumSet.noneOf(Category.class)).stream().toList(),
                    work.itinerary(), new FareSelection(work.fare()),
                    new NormalizedCriteria(round(work.normalizedPrice()), round(work.normalizedDuration()),
                            round(work.normalizedStops()), round(work.normalizedBaggage())),
                    new Explanation(explanation, hasAiReason ? ExplanationSource.LLM_ASSISTED : ExplanationSource.JAVA));
        }).toList();

        return new Response(request.origin().toUpperCase(Locale.ROOT), request.destination().toUpperCase(Locale.ROOT),
                request.departureDate(), passengers, priority, weights, FORMULA, recommendations);
    }

    private Map<Long, EnumSet<Category>> categoryLeaders(List<Work> ranked, AppliedWeights weights) {
        Map<Long, EnumSet<Category>> result = new HashMap<>();
        addCategory(result, ranked.stream().min(Comparator.comparing((Work w) -> w.fare().pricePerPassenger())
                .thenComparingLong(w -> w.itinerary().totalDurationMinutes()).thenComparing(w -> w.itinerary().itineraryId())).orElseThrow(), Category.CHEAPEST);
        addCategory(result, ranked.stream().min(Comparator.comparingLong((Work w) -> w.itinerary().totalDurationMinutes())
                .thenComparing(w -> w.fare().pricePerPassenger()).thenComparing(w -> w.itinerary().itineraryId())).orElseThrow(), Category.FASTEST);
        addCategory(result, ranked.stream().min(Comparator.comparingInt((Work w) -> w.itinerary().numberOfStops())
                .thenComparing(w -> w.fare().pricePerPassenger()).thenComparing(w -> w.itinerary().itineraryId())).orElseThrow(), Category.FEWEST_STOPS);
        ranked.stream().filter(w -> hasCheckedBaggage(w.fare())).min(Comparator.comparingDouble((Work w) -> weightedScore(w, weights))
                .thenComparing(w -> w.fare().pricePerPassenger()).thenComparing(w -> w.itinerary().itineraryId()))
                .ifPresent(w -> addCategory(result, w, Category.CHECKED_BAGGAGE_INCLUDED));
        return result;
    }

    private static void addCategory(Map<Long, EnumSet<Category>> categories, Work work, Category category) {
        categories.computeIfAbsent(work.itinerary().itineraryId(), ignored -> EnumSet.noneOf(Category.class)).add(category);
    }

    private List<Work> selectUnique(List<Work> ranked, Map<Long, EnumSet<Category>> categories, int maxResults) {
        LinkedHashSet<Long> selectedIds = new LinkedHashSet<>();
        for (Category category : List.of(Category.BEST_OVERALL, Category.CHEAPEST, Category.FASTEST, Category.BEST_MATCH,
                Category.FEWEST_STOPS, Category.CHECKED_BAGGAGE_INCLUDED)) {
            ranked.stream().filter(w -> categories.getOrDefault(w.itinerary().itineraryId(), EnumSet.noneOf(Category.class)).contains(category))
                    .findFirst().ifPresent(w -> { if (selectedIds.size() < maxResults) selectedIds.add(w.itinerary().itineraryId()); });
        }
        ranked.stream().limit(maxResults).forEach(w -> { if (selectedIds.size() < maxResults) selectedIds.add(w.itinerary().itineraryId()); });
        Map<Long, Work> byId = ranked.stream().collect(Collectors.toMap(w -> w.itinerary().itineraryId(), Function.identity()));
        return selectedIds.stream().map(byId::get).sorted(Comparator.comparingInt(w -> ranked.indexOf(w))).toList();
    }

    private List<Work> normalize(List<Work> values) {
        BigDecimal minPrice = values.stream().map(w -> w.fare().pricePerPassenger()).min(BigDecimal::compareTo).orElse(BigDecimal.ZERO);
        BigDecimal maxPrice = values.stream().map(w -> w.fare().pricePerPassenger()).max(BigDecimal::compareTo).orElse(BigDecimal.ZERO);
        long minDuration = values.stream().mapToLong(w -> w.itinerary().totalDurationMinutes()).min().orElse(0);
        long maxDuration = values.stream().mapToLong(w -> w.itinerary().totalDurationMinutes()).max().orElse(0);
        int minStops = values.stream().mapToInt(w -> w.itinerary().numberOfStops()).min().orElse(0);
        int maxStops = values.stream().mapToInt(w -> w.itinerary().numberOfStops()).max().orElse(0);
        return values.stream().map(work -> work.withNormalized(
                normalize(work.fare().pricePerPassenger(), minPrice, maxPrice),
                normalize(work.itinerary().totalDurationMinutes(), minDuration, maxDuration),
                normalize(work.itinerary().numberOfStops(), minStops, maxStops),
                hasCheckedBaggage(work.fare()) ? 0d : 1d)).toList();
    }

    private Pair selectFare(ItineraryResponse itinerary, BaggagePreference baggagePreference, BigDecimal maxBudget) {
        Comparator<FareOption> comparator = Comparator.comparing(FareOption::pricePerPassenger)
                .thenComparing(FareOption::fareId);
        return itinerary.fares().stream()
                .filter(fare -> baggagePreference != BaggagePreference.CHECKED_BAG_INCLUDED || hasCheckedBaggage(fare))
                .filter(fare -> maxBudget == null || fare.pricePerPassenger().compareTo(maxBudget) <= 0)
                .min(comparator).map(fare -> new Pair(itinerary, fare)).orElse(null);
    }

    private static boolean hasCheckedBaggage(FareOption fare) {
        return fare.checkedBagsIncluded() != null && fare.checkedBagsIncluded() > 0;
    }

    private static double weightedScore(Work w, AppliedWeights weights) {
        return weights.price() * w.normalizedPrice() + weights.duration() * w.normalizedDuration()
                + weights.stops() * w.normalizedStops() + weights.baggage() * w.normalizedBaggage();
    }

    private ExplanationFact explanationFact(Work work, Set<Category> categories, int rank) {
        ItineraryResponse flight = work.itinerary();
        List<String> airlines = flight.segments().stream().map(s -> s.airline().name()).distinct().toList();
        return new ExplanationFact(flight.itineraryId(), rank, categories == null ? List.of() : categories.stream().toList(),
                String.join(", ", airlines), work.fare().pricePerPassenger(), work.fare().currency(),
                flight.totalDurationMinutes(), flight.numberOfStops(), hasCheckedBaggage(work.fare()),
                flight.departureTime().toString(), flight.arrivalTime().toString(),
                flight.layovers().stream().map(FlightSearchDtos.LayoverResponse::durationMinutes).toList());
    }

    private String deterministicExplanation(Work work, Set<Category> categories, List<Work> ranked) {
        List<String> parts = new ArrayList<>();
        ItineraryResponse flight = work.itinerary();
        List<String> airlines = flight.segments().stream().map(s -> s.airline().name()).distinct().toList();
        parts.add("Operat de " + String.join(", ", airlines) + ", cu tarif de " + work.fare().pricePerPassenger()
                + " " + work.fare().currency() + " per pasager și durată totală de " + flight.totalDurationMinutes() + " minute.");
        if (categories != null && categories.contains(Category.BEST_OVERALL)) parts.add("Are cel mai bun scor ponderat dintre opțiunile eligibile.");
        if (categories != null && categories.contains(Category.CHEAPEST)) parts.add("Este opțiunea eligibilă cu cel mai mic tarif selectat.");
        if (categories != null && categories.contains(Category.FASTEST)) parts.add("Are cea mai scurtă durată totală.");
        if (categories != null && categories.contains(Category.FEWEST_STOPS)) parts.add("Are cele mai puține opriri: " + flight.numberOfStops() + ".");
        if (hasCheckedBaggage(work.fare())) parts.add("Tariful selectat include " + work.fare().checkedBagsIncluded() + " bagaje de cală.");
        else parts.add("Tariful selectat nu include bagaj de cală; verifică opțiunile tarifare afișate.");
        if (!flight.layovers().isEmpty()) parts.add("Escalele durează " + flight.layovers().stream().map(l -> l.durationMinutes() + " min").collect(Collectors.joining(", ")) + ".");
        return String.join(" ", parts);
    }

    private String explanationText(Work work, Set<Category> categories, List<LlmRecommendationExplanationService.ReasonCode> codes,
                                  List<Work> ranked) {
        List<String> parts = new ArrayList<>();
        parts.add(deterministicExplanation(work, categories, ranked));
        codes.forEach(code -> parts.add(renderReason(code, work)));
        return String.join(" ", parts);
    }

    private static boolean isFactValid(LlmRecommendationExplanationService.ReasonCode code, Work work,
            List<Work> ranked) {
        BigDecimal minPrice = ranked.stream().map(w -> w.fare().pricePerPassenger()).min(BigDecimal::compareTo).orElseThrow();
        long minDuration = ranked.stream().mapToLong(w -> w.itinerary().totalDurationMinutes()).min().orElseThrow();
        int minStops = ranked.stream().mapToInt(w -> w.itinerary().numberOfStops()).min().orElseThrow();
        return switch (code) {
            case LOWEST_PRICE -> work.fare().pricePerPassenger().compareTo(minPrice) == 0;
            case FASTEST -> work.itinerary().totalDurationMinutes() == minDuration;
            case FEWEST_STOPS -> work.itinerary().numberOfStops() == minStops;
            case CHECKED_BAG_INCLUDED -> hasCheckedBaggage(work.fare());
            case LOW_PRICE -> work.fare().pricePerPassenger().compareTo(minPrice) > 0;
            case LONGER_THAN_FASTEST -> work.itinerary().totalDurationMinutes() > minDuration;
            case MORE_STOPS_THAN_MINIMUM -> work.itinerary().numberOfStops() > minStops;
            case NO_CHECKED_BAG -> !hasCheckedBaggage(work.fare());
        };
    }

    private static String renderReason(LlmRecommendationExplanationService.ReasonCode code, Work work) {
        return switch (code) {
            case LOWEST_PRICE -> "Are cel mai mic tarif per pasager dintre zborurile eligibile.";
            case FASTEST -> "Are cea mai scurtă durată totală dintre opțiunile eligibile.";
            case FEWEST_STOPS -> "Are cel mai mic număr de opriri dintre opțiunile eligibile.";
            case CHECKED_BAG_INCLUDED -> "Tariful ales include " + work.fare().checkedBagsIncluded() + " bagaje de cală.";
            case LOW_PRICE -> "Tariful este mai mare decât cel mai ieftin dintre zborurile eligibile.";
            case LONGER_THAN_FASTEST -> "Durata este mai mare decât cea mai rapidă opțiune eligibilă.";
            case MORE_STOPS_THAN_MINIMUM -> "Are mai multe opriri decât opțiunea cu cele mai puține opriri.";
            case NO_CHECKED_BAG -> "Tariful selectat nu include bagaj de cală.";
        };
    }

    private AppliedWeights resolveWeights(Request request, Priority priority) {
        Weights supplied = request.weights();
        boolean any = supplied != null && (supplied.price() != null || supplied.duration() != null || supplied.stops() != null || supplied.baggage() != null);
        if (any) {
            if (priority != Priority.CUSTOM && request.priority() != null) throw new BusinessRuleException("Custom weights require priority=CUSTOM");
            if (supplied.price() == null || supplied.duration() == null || supplied.stops() == null || supplied.baggage() == null) {
                throw new BusinessRuleException("Provide all four weights: price, duration, stops and baggage");
            }
            double sum = supplied.price() + supplied.duration() + supplied.stops() + supplied.baggage();
            if (!Double.isFinite(sum) || sum <= 0) throw new BusinessRuleException("At least one preference weight must be greater than zero");
            return new AppliedWeights(supplied.price() / sum, supplied.duration() / sum,
                    supplied.stops() / sum, supplied.baggage() / sum);
        }
        if (priority == Priority.CUSTOM) throw new BusinessRuleException("priority=CUSTOM requires all four weights");
        return switch (priority) {
            case CHEAPEST -> new AppliedWeights(1, 0, 0, 0);
            case FASTEST -> new AppliedWeights(0, 1, 0, 0);
            case FEWEST_STOPS -> new AppliedWeights(0, 0, 1, 0);
            case CHECKED_BAGGAGE -> new AppliedWeights(0.25, 0.15, 0.10, 0.50);
            case BEST_OVERALL -> DEFAULT_WEIGHTS;
            case CUSTOM -> throw new BusinessRuleException("Custom preference weights are required");
        };
    }

    private static Priority effectivePriority(Request request) {
        if (request.priority() != null) return request.priority();
        if (request.weights() != null && (request.weights().price() != null || request.weights().duration() != null
                || request.weights().stops() != null || request.weights().baggage() != null)) return Priority.CUSTOM;
        return Priority.BEST_OVERALL;
    }

    private static void validate(Request request) {
        if (request == null) throw new BusinessRuleException("Recommendation request is required");
        if (request.origin() == null || !request.origin().trim().matches("(?i)[a-z]{3}")
                || request.destination() == null || !request.destination().trim().matches("(?i)[a-z]{3}")
                || request.departureDate() == null) throw new BusinessRuleException("Valid origin, destination and departure date are required");
        if (request.origin().equalsIgnoreCase(request.destination())) throw new BusinessRuleException("Origin and destination must differ");
        if (request.departureDate().isBefore(java.time.LocalDate.now())) throw new BusinessRuleException("Departure date cannot be in the past");
        if (request.maxBudget() != null && request.maxBudget().signum() <= 0) throw new BusinessRuleException("Maximum budget must be positive");
        if (request.maxDurationMinutes() != null && request.maxDurationMinutes() <= 0) throw new BusinessRuleException("Maximum duration must be positive");
        if (request.maxStops() != null && request.maxStops() < 0) throw new BusinessRuleException("Maximum stops cannot be negative");
        if (request.minDurationMinutes() != null && request.minDurationMinutes() <= 0) throw new BusinessRuleException("Minimum duration must be positive");
        if (request.maxLayoverMinutes() != null && request.maxLayoverMinutes() <= 0) throw new BusinessRuleException("Maximum layover must be positive");
        if (request.weights() != null) {
        List<Double> values = Arrays.asList(request.weights().price(), request.weights().duration(), request.weights().stops(), request.weights().baggage())
                    .stream().filter(Objects::nonNull).toList();
            if (values.stream().anyMatch(value -> !Double.isFinite(value) || value < 0)) {
                throw new BusinessRuleException("Weights must be finite and non-negative");
            }
        }
    }

    private static double normalize(BigDecimal value, BigDecimal min, BigDecimal max) {
        if (max.compareTo(min) == 0) return 0;
        return value.subtract(min).divide(max.subtract(min), 8, RoundingMode.HALF_UP).doubleValue();
    }

    private static double normalize(long value, long min, long max) { return max == min ? 0 : (double) (value - min) / (max - min); }
    private static double normalize(int value, int min, int max) { return max == min ? 0 : (double) (value - min) / (max - min); }
    private static double round(double value) { return Math.round(value * 1_000_000d) / 1_000_000d; }

    private record Pair(ItineraryResponse itinerary, FareOption fare) { }
    private record Work(ItineraryResponse itinerary, FareOption fare,
                        double normalizedPrice, double normalizedDuration, double normalizedStops, double normalizedBaggage) {
        private Work(ItineraryResponse itinerary, FareOption fare) {
            this(itinerary, fare, 0, 0, 0, 0);
        }
        private Work withNormalized(double price, double duration, double stops, double baggage) {
            return new Work(itinerary, fare, price, duration, stops, baggage);
        }
    }
}
