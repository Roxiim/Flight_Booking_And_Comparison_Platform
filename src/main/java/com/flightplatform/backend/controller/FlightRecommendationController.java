package com.flightplatform.backend.controller;

import com.flightplatform.backend.dto.FlightRecommendationDtos;
import com.flightplatform.backend.service.FlightRecommendationService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/flights")
@RequiredArgsConstructor
public class FlightRecommendationController {
    private final FlightRecommendationService recommendationService;

    @PostMapping("/recommendations")
    public FlightRecommendationDtos.Response recommend(@Valid @RequestBody FlightRecommendationDtos.Request request) {
        return recommendationService.recommend(request);
    }
}
