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
                          @Size(max = 100) String timezone,
                          /* check-in phase 1: ISO-3166 alpha-2, decides whether a segment is international */
                          @NotBlank @Pattern(regexp = "(?i)[a-z]{2}", message = "Use a two-letter ISO country code") String countryCode) { }
    public record Response(Long id, String name, String iataCode, String city, String country, String timezone, String countryCode) { }
}
