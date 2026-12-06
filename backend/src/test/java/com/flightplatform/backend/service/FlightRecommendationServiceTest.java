package com.flightplatform.backend.service;

import com.flightplatform.backend.dto.FlightRecommendationDtos;
import com.flightplatform.backend.dto.FlightSearchDtos;
import com.flightplatform.backend.entity.CabinClass;
import com.flightplatform.backend.exception.BusinessRuleException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class FlightRecommendationServiceTest {
    @Mock FlightSearchService searchService;
    @Mock LlmRecommendationExplanationService explanationService;
    @InjectMocks FlightRecommendationService service;

    @Test
    void normalizesWeightsRanksDeterministicallyAndReturnsDistinctDatabaseCandidates() {
        when(searchService.searchAll(any())).thenReturn(List.of(itinerary(2L, "200.00", 120, 0, false),
                itinerary(1L, "100.00", 300, 1, true)));
        when(explanationService.selectReasons(any())).thenReturn(Map.of());
        var request = request(FlightRecommendationDtos.Priority.CUSTOM,
                new FlightRecommendationDtos.Weights(2d, 0d, 0d, 0d), null, null);

        var first = service.recommend(request);
        var second = service.recommend(request);

        assertEquals(1L, first.recommendations().getFirst().itineraryId());
        assertEquals(0d, first.appliedWeights().duration());
        assertEquals(1d, first.appliedWeights().price());
        assertEquals(List.of(1L, 2L), first.recommendations().stream().map(FlightRecommendationDtos.Recommendation::itineraryId).toList());
        assertEquals(first.recommendations().stream().map(FlightRecommendationDtos.Recommendation::itineraryId).toList(),
                second.recommendations().stream().map(FlightRecommendationDtos.Recommendation::itineraryId).toList());
        assertEquals(FlightRecommendationDtos.ExplanationSource.JAVA, first.recommendations().getFirst().explanation().source());
    }

    @Test
    void rejectsZeroOrPartialCustomWeightSets() {
        var zeroWeights = request(FlightRecommendationDtos.Priority.CUSTOM,
                new FlightRecommendationDtos.Weights(0d, 0d, 0d, 0d), null, null);
        var partialWeights = request(FlightRecommendationDtos.Priority.CUSTOM,
                new FlightRecommendationDtos.Weights(1d, null, 0d, 0d), null, null);
        assertThrows(BusinessRuleException.class, () -> service.recommend(zeroWeights));
        assertThrows(BusinessRuleException.class, () -> service.recommend(partialWeights));
    }

    @Test
    void appliesStopLimitAndCheckedBaggagePreferenceToRealFareOptions() {
        when(searchService.searchAll(any())).thenReturn(List.of(itinerary(1L, "100.00", 300, 2, false),
                itinerary(2L, "140.00", 350, 1, true)));
        when(explanationService.selectReasons(any())).thenReturn(Map.of());
        var response = service.recommend(request(FlightRecommendationDtos.Priority.CHECKED_BAGGAGE, null,
                1, FlightRecommendationDtos.BaggagePreference.CHECKED_BAG_INCLUDED));
        assertEquals(List.of(2L), response.recommendations().stream().map(FlightRecommendationDtos.Recommendation::itineraryId).toList());
        assertTrue(response.recommendations().getFirst().selectedFare().fare().checkedBagsIncluded() > 0);
    }

    @Test
    void comparesEligibleFlightsAcrossAirlinesWithoutPreferredAirlineRestriction() {
        when(searchService.searchAll(any())).thenReturn(List.of(
                itinerary(1L, "140.00", 90, 0, false, 11L, "EA", "Example Air"),
                itinerary(2L, "80.00", 300, 1, false, 12L, "BA", "Balance Air"),
                itinerary(3L, "120.00", 180, 0, false, 13L, "QA", "Quick Air")));
        when(explanationService.selectReasons(any())).thenReturn(Map.of());
        var request = new FlightRecommendationDtos.Request("OTP", "CDG", LocalDate.now().plusDays(5), 1,
                CabinClass.ECONOMY, null, null, null, List.of(11L), null,
                FlightRecommendationDtos.Priority.BEST_OVERALL, null, 5,
                null, null, null, null, null, null, null);

        var recommendations = service.recommend(request).recommendations();

        assertEquals(List.of(1L, 2L, 3L), recommendations.stream()
                .map(FlightRecommendationDtos.Recommendation::itineraryId).sorted().toList());
        assertTrue(recommendations.stream().anyMatch(r -> r.itineraryId() == 2L
                && r.categories().contains(FlightRecommendationDtos.Category.CHEAPEST)));
        assertTrue(recommendations.stream().anyMatch(r -> r.itineraryId() == 1L
                && r.categories().contains(FlightRecommendationDtos.Category.FASTEST)));
    }

    private static FlightRecommendationDtos.Request request(FlightRecommendationDtos.Priority priority,
            FlightRecommendationDtos.Weights weights, Integer maxStops, FlightRecommendationDtos.BaggagePreference baggage) {
        return new FlightRecommendationDtos.Request("OTP", "CDG", LocalDate.now().plusDays(5), 1,
                CabinClass.ECONOMY, null, null, maxStops, null, baggage, priority, weights, 5,
                null, null, null, null, null, null, null);
    }

    private static FlightSearchDtos.ItineraryResponse itinerary(Long id, String price, long duration, int stops, boolean checkedBag) {
        return itinerary(id, price, duration, stops, checkedBag, 11L, "EA", "Example Air");
    }

    private static FlightSearchDtos.ItineraryResponse itinerary(Long id, String price, long duration, int stops,
            boolean checkedBag, Long airlineId, String airlineCode, String airlineName) {
        var airline = new FlightSearchDtos.AirlineSummary(airlineId, airlineName, airlineCode);
        var origin = new FlightSearchDtos.AirportSummary(21L, "Origin", "OTP", "Bucharest", "Romania");
        var destination = new FlightSearchDtos.AirportSummary(22L, "Destination", "CDG", "Paris", "France");
        var departure = LocalDateTime.now().plusDays(5).withHour(8).withMinute(0).withSecond(0).withNano(0);
        var arrival = departure.plusMinutes(duration);
        var fare = new FlightSearchDtos.FareOption(id * 10, "Standard", new BigDecimal(price), new BigDecimal(price), "EUR",
                CabinClass.ECONOMY, true, false, checkedBag ? 1 : 0, checkedBag ? new BigDecimal("20.00") : null,
                true, true, List.of());
        var segment = new FlightSearchDtos.SegmentResponse(id * 100, 1, airline, 31L, "Aircraft", airlineCode + "123",
                origin, destination, departure, arrival, duration);
        return new FlightSearchDtos.ItineraryResponse(id, airline, null, origin, destination, departure, arrival,
                duration, stops, "SCHEDULED", List.of(segment), List.of(), List.of(fare), new BigDecimal(price),
                new BigDecimal(price), "EUR", 1, 20, List.of());
    }
}
