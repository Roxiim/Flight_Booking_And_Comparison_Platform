package com.flightplatform.backend.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import java.math.BigDecimal;

public final class BookingAddonDtos {
    private BookingAddonDtos() { }
    public record Request(@NotNull Long addonId, Long passengerId, @NotNull @Positive Integer quantity) { }
    public record Response(Long id, Long bookingFlightId, Long passengerId, Long addonId,
                           String addonName, Integer quantity, BigDecimal priceAtBooking,
                           BigDecimal lineTotal) { }
}
