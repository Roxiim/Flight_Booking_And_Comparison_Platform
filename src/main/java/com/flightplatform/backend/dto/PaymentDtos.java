package com.flightplatform.backend.dto;

import com.flightplatform.backend.entity.PaymentMethod;
import com.flightplatform.backend.entity.PaymentStatus;
import jakarta.validation.constraints.NotNull;
import java.math.BigDecimal;
import java.time.LocalDateTime;

public final class PaymentDtos {
    private PaymentDtos() { }
    public record CreateRequest(@NotNull PaymentMethod paymentMethod) { }
    public record SimulationRequest(@NotNull Boolean successful) { }
    public record Response(Long id, Long bookingId, BigDecimal amount, String currency,
                           PaymentMethod paymentMethod, PaymentStatus status,
                           String transactionReference, LocalDateTime paymentDate) { }
    public record ProcessingResponse(Response payment, BookingDtos.SummaryResponse booking) { }
}
