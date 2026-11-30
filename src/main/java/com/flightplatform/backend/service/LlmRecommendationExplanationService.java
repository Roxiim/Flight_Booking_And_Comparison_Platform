package com.flightplatform.backend.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.flightplatform.backend.dto.FlightRecommendationDtos.ExplanationFact;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Optional OpenAI-compatible explanation adapter. It returns only validated reason codes, never flight facts. */
@Service
public class LlmRecommendationExplanationService {
    private static final int MAX_FACTS = 5;
    private final ObjectMapper objectMapper;
    private final boolean enabled;
    private final String apiKey;
    private final String baseUrl;
    private final String model;
    private final String provider;
    private final RestClient client;

    public LlmRecommendationExplanationService(
            @Value("${recommendation.llm.enabled:false}") boolean enabled,
            @Value("${recommendation.llm.api-key:}") String apiKey,
            @Value("${recommendation.llm.base-url:https://api.openai.com/v1}") String baseUrl,
            @Value("${recommendation.llm.model:gpt-4o-mini}") String model,
            @Value("${recommendation.llm.provider:openai-compatible}") String provider,
            @Value("${recommendation.llm.timeout-ms:2500}") int timeoutMillis) {
        this.objectMapper = new ObjectMapper();
        this.enabled = enabled;
        this.apiKey = apiKey == null ? "" : apiKey.trim();
        this.baseUrl = baseUrl == null ? "" : baseUrl.replaceAll("/+$", "");
        this.model = model;
        this.provider = provider;
        SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
        requestFactory.setConnectTimeout(Duration.ofMillis(Math.max(100, timeoutMillis)));
        requestFactory.setReadTimeout(Duration.ofMillis(Math.max(100, timeoutMillis)));
        this.client = RestClient.builder().requestFactory(requestFactory).build();
    }

    public Map<Long, ReasonSelection> selectReasons(List<ExplanationFact> facts) {
        if (!enabled || apiKey.isBlank() || facts == null || facts.isEmpty()
                || !"openai-compatible".equalsIgnoreCase(provider)) return Map.of();
        List<ExplanationFact> batch = facts.stream().limit(MAX_FACTS).toList();
        try {
            String response = client.post().uri(baseUrl + "/chat/completions")
                    .contentType(MediaType.APPLICATION_JSON)
                    .accept(MediaType.APPLICATION_JSON)
                    .header("Authorization", "Bearer " + apiKey)
                    .body(Map.of(
                            "model", model,
                            "temperature", 0,
                            "max_tokens", 450,
                            "messages", List.of(
                                    Map.of("role", "system", "content", systemPrompt()),
                                    Map.of("role", "user", "content", objectMapper.writeValueAsString(batch)))))
                    .retrieve().body(String.class);
            return parse(response, batch);
        } catch (java.io.IOException | RuntimeException ignored) {
            // Recommendation scores and Java explanations remain available if the provider fails.
            return Map.of();
        }
    }

    private Map<Long, ReasonSelection> parse(String response, List<ExplanationFact> facts) throws java.io.IOException {
        if (response == null || response.isBlank()) return Map.of();
        JsonNode root = objectMapper.readTree(response);
        String content = root.path("choices").path(0).path("message").path("content").asText("");
        if (content.isBlank()) return Map.of();
        content = content.trim().replaceAll("^```(?:json)?\\s*", "").replaceAll("\\s*```$", "");
        JsonNode generated = objectMapper.readTree(content);
        JsonNode rows = generated.isArray() ? generated : generated.path("recommendations");
        if (!rows.isArray()) return Map.of();
        Set<Long> allowedIds = new HashSet<>(); facts.forEach(fact -> allowedIds.add(fact.itineraryId()));
        Map<Long, ReasonSelection> selected = new HashMap<>();
        for (JsonNode row : rows) {
            if (!row.hasNonNull("itineraryId") || !row.path("itineraryId").canConvertToLong()) continue;
            long id = row.path("itineraryId").asLong();
            if (!allowedIds.contains(id) || selected.containsKey(id) || !row.path("reasons").isArray()) continue;
            List<ReasonCode> codes = new ArrayList<>();
            for (JsonNode reason : row.path("reasons")) {
                if (!reason.isTextual()) continue;
                try {
                    ReasonCode code = ReasonCode.valueOf(reason.asText());
                    if (!codes.contains(code)) codes.add(code);
                } catch (IllegalArgumentException ignored) {
                    // Unknown claims are ignored and cannot become user-facing text.
                }
            }
            if (!codes.isEmpty()) selected.put(id, new ReasonSelection(codes));
        }
        return Map.copyOf(selected);
    }

    private static String systemPrompt() {
        return "Choose up to three true reason codes for each provided itinerary. Return only JSON: "
                + "{\"recommendations\":[{\"itineraryId\":number,\"reasons\":[codes]}]}. "
                + "Never create IDs, facts, prose, rankings, prices, availability, or flight details. "
                + "Allowed codes: LOWEST_PRICE, FASTEST, FEWEST_STOPS, CHECKED_BAG_INCLUDED, "
                + "LOW_PRICE, LONGER_THAN_FASTEST, MORE_STOPS_THAN_MINIMUM, NO_CHECKED_BAG. "
                + "Use only IDs present in the input. Java validates every selected code against database-backed facts.";
    }

    public enum ReasonCode { LOWEST_PRICE, FASTEST, FEWEST_STOPS, CHECKED_BAG_INCLUDED,
        LOW_PRICE, LONGER_THAN_FASTEST, MORE_STOPS_THAN_MINIMUM, NO_CHECKED_BAG }
    public record ReasonSelection(List<ReasonCode> codes) { }
}
