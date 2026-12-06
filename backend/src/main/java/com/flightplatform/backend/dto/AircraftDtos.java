package com.flightplatform.backend.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import jakarta.validation.constraints.Pattern;

public final class AircraftDtos {
    private AircraftDtos() { }
    public record Request(@NotNull Long airlineId, @NotBlank @Size(max = 100) String model,
                          @NotBlank @Size(max = 30) String registrationNumber,
                          @NotNull @Positive @jakarta.validation.constraints.Max(853) Integer totalSeats,
                          @Pattern(regexp = "[A-Z](,[A-Z])*", message = "Use aisle markers such as C or C,G") String aisleAfterColumns,
                          /* check-in phase 1 (D-CI-2): EUR price of a STANDARD seat; null keeps the current value (8.00 on create) */
                          @jakarta.validation.constraints.DecimalMin("0.00") @jakarta.validation.constraints.Digits(integer = 8, fraction = 2)
                          java.math.BigDecimal standardSeatPrice) {
        public Request(Long airlineId, String model, String registrationNumber, Integer totalSeats) {
            this(airlineId, model, registrationNumber, totalSeats, "C", null);
        }
        public Request(Long airlineId, String model, String registrationNumber, Integer totalSeats, String aisleAfterColumns) {
            this(airlineId, model, registrationNumber, totalSeats, aisleAfterColumns, null);
        }
    }
    public record Response(Long id, Long airlineId, String airlineName, String model,
                           String registrationNumber, Integer totalSeats, String aisleAfterColumns,
                           java.math.BigDecimal standardSeatPrice) {
        public Response(Long id, Long airlineId, String airlineName, String model, String registrationNumber, Integer totalSeats) {
            this(id, airlineId, airlineName, model, registrationNumber, totalSeats, "C", null);
        }
    }
}
