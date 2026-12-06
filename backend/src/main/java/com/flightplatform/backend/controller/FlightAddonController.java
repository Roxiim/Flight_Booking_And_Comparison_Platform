package com.flightplatform.backend.controller;

import com.flightplatform.backend.dto.FlightAddonPriceDtos;
import com.flightplatform.backend.repository.FlightAddonPriceRepository;
import com.flightplatform.backend.repository.FlightRepository;
import com.flightplatform.backend.exception.ResourceNotFoundException;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;
import java.util.List;

@RestController
@RequestMapping("/api/v1/flights/{flightId}/addons")
@RequiredArgsConstructor
public class FlightAddonController {
    private final FlightAddonPriceRepository prices;
    private final FlightRepository flights;

    @GetMapping
    public List<FlightAddonPriceDtos.Response> list(@PathVariable Long flightId) {
        if (!flights.existsById(flightId)) throw new ResourceNotFoundException("Flight", flightId);
        return prices.findByFlight_Id(flightId).stream().map(offer -> new FlightAddonPriceDtos.Response(
                offer.getAddon().getId(), offer.getAddon().getName(), offer.getAddon().getDescription(),
                offer.getAddon().getAddonType(), offer.getAddon().getBaggageWeightKg(), offer.getPrice(), offer.getCurrency(), offer.getAddon().getCode())).toList();
    }
}
