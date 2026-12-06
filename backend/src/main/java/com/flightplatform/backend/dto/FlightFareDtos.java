package com.flightplatform.backend.dto;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;

public final class FlightFareDtos {
    private FlightFareDtos() { }
    public record Request(@NotBlank @Size(max = 100) String fareName,
                          @NotNull @DecimalMin("0.00") @Digits(integer = 8, fraction = 2) BigDecimal price,
                          @Pattern(regexp = "(?i)[a-z]{3}") String currency,
                          Boolean personalItemIncluded, Boolean cabinBagIncluded,
                          @PositiveOrZero Integer checkedBagsIncluded,
                          @DecimalMin("0.00") @Digits(integer = 3, fraction = 2) BigDecimal checkedBagWeightKg,
                          Boolean changesAllowed, Boolean refundAllowed) { }
    public record Response(Long id, Long flightId, String fareName, BigDecimal price, String currency,
                           Boolean personalItemIncluded, Boolean cabinBagIncluded, Integer checkedBagsIncluded,
                           BigDecimal checkedBagWeightKg, Boolean changesAllowed, Boolean refundAllowed,
                           Integer personalItemLengthCm, Integer personalItemWidthCm, Integer personalItemHeightCm,
                           boolean baseTicket) { }
}
