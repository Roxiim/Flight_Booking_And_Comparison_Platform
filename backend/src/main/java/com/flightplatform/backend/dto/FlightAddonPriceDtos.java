package com.flightplatform.backend.dto;

import com.flightplatform.backend.entity.AddonType;
import java.math.BigDecimal;

public final class FlightAddonPriceDtos {
    private FlightAddonPriceDtos() { }
    public record Response(Long addonId, String name, String description, AddonType type,
                           Integer baggageWeightKg, BigDecimal price, String currency,
                           /** stable system code (e.g. PRIORITY_BOARDING), null for ordinary add-ons */ String code) { }
}
