package com.flightplatform.backend.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public final class AuthDtos {
    private AuthDtos() { }

    public record RegisterRequest(@NotBlank @Size(max = 100) String firstName,
                                  @NotBlank @Size(max = 100) String lastName,
                                  @NotBlank @Email @Size(max = 150) String email,
                                  @NotBlank @Size(min = 12, max = 128) String password,
                                  @Size(max = 20) String phoneNumber) { }

    public record LoginRequest(@NotBlank @Email @Size(max = 150) String email,
                               @NotBlank @Size(max = 128) String password) { }

    public record TokenResponse(String accessToken, String tokenType, long expiresInSeconds,
                                UserDtos.Response user) { }
}
