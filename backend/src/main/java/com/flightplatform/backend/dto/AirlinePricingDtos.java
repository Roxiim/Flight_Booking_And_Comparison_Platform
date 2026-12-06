package com.flightplatform.backend.dto;

import com.flightplatform.backend.entity.AddonType;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import java.math.BigDecimal;

public final class AirlinePricingDtos {
    private AirlinePricingDtos() { }

    /** DA-7: the airline admin's base fare editor (EUR only, DA-2). Null conditions keep the current values. */
    public record FareRequest(@NotNull @DecimalMin(value = "0.00", inclusive = false) @Digits(integer = 8, fraction = 2) BigDecimal price,
                              Boolean changesAllowed, Boolean refundAllowed) { }

    public record AddonPriceRequest(@NotNull @Positive Long addonId,
                                   @NotNull @DecimalMin("0.00") @Digits(integer = 8, fraction = 2) BigDecimal price,
                                   @Pattern(regexp = "(?i)[a-z]{3}") String currency) { }

    /** A-08: pricing statistics computed with count queries. */
    public record Summary(long flights, long flightsWithBaseFare, long configuredFares, long addonOffers, long baggageOffers) { }

    public record AddonPrice(Long flightId, Long addonId, String name, String description,
                             AddonType type, Integer baggageWeightKg, BigDecimal price, String currency) { }
}
