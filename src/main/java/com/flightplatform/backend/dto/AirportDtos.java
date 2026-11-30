package com.flightplatform.backend.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public final class AirportDtos {
    private AirportDtos() { }
    public record Request(@NotBlank @Size(max = 200) String name,
                          @NotBlank @Pattern(regexp = "(?i)[a-z]{3}") String iataCode,
                          @NotBlank @Size(max = 100) String city,
                          @NotBlank @Size(max = 100) String country,
                          @Size(max = 100) String timezone) { }
    public record Response(Long id, String name, String iataCode, String city, String country, String timezone) { }
}
