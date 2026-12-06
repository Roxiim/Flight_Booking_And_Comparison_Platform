package com.flightplatform.backend.dto;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import com.flightplatform.backend.entity.AddonType;
import java.math.BigDecimal;

public final class AddonDtos {
    private AddonDtos() { }
    public record Request(@NotBlank @Size(max = 100) String name,
                          @Size(max = 255) String description,
                          @NotNull @DecimalMin("0.00") BigDecimal price,
                          @Pattern(regexp = "(?i)[a-z]{3}") String currency,
                          AddonType addonType,
                          Integer baggageWeightKg) { }
    /** {@code code} marks a system add-on (e.g. PRIORITY_BOARDING, check-in phase 1); it cannot be deleted. */
    public record Response(Long id, String name, String description, BigDecimal price, String currency,
                           AddonType type, Integer baggageWeightKg, String code, boolean system) { }
}
