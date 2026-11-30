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
                          @NotNull @Positive Integer totalSeats,
                          @Pattern(regexp = "[A-Z](,[A-Z])*", message = "Use aisle markers such as C or C,G") String aisleAfterColumns) {
        public Request(Long airlineId, String model, String registrationNumber, Integer totalSeats) {
            this(airlineId, model, registrationNumber, totalSeats, "C");
        }
    }
    public record Response(Long id, Long airlineId, String airlineName, String model,
                           String registrationNumber, Integer totalSeats, String aisleAfterColumns) {
        public Response(Long id, Long airlineId, String airlineName, String model, String registrationNumber, Integer totalSeats) {
            this(id, airlineId, airlineName, model, registrationNumber, totalSeats, "C");
        }
    }
}
