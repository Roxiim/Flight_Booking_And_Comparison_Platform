package com.flightplatform.backend.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.time.LocalDateTime;

public final class AirlineDtos {
    private AirlineDtos() { }
    public record Request(@NotBlank @Size(max = 150) String name,
                          @NotBlank @Size(max = 10) String code,
                          @NotBlank @Size(max = 100) String country,
                          @Size(max = 255) String website,
                          @Email @Size(max = 150) String supportEmail) { }
    public record Response(Long id, String name, String code, String country, String website,
                           String supportEmail, LocalDateTime createdAt) { }
}
