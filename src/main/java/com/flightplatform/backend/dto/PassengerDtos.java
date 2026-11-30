package com.flightplatform.backend.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PastOrPresent;
import jakarta.validation.constraints.Size;
import jakarta.validation.constraints.Pattern;
import java.time.LocalDate;

public final class PassengerDtos {
    private PassengerDtos() { }
    public record Request(@NotBlank @Size(max = 100) String firstName,
                          @NotBlank @Size(max = 100) String lastName,
                          @NotNull(message = "Date of birth is required")
                          @PastOrPresent(message = "Date of birth cannot be in the future") LocalDate dateOfBirth,
                          @Size(max = 50) String passportNumber,
                          @Size(max = 100) String nationality,
                          @NotBlank @Size(max = 25)
                          @Pattern(regexp = "^(?:\\+[1-9]|00[1-9])[0-9 ()-]{6,22}$",
                                  message = "Enter an international phone number with a country code") String phoneNumber) { }
    public record Response(Long id, Long bookingId, String firstName, String lastName,
                           LocalDate dateOfBirth, String passportNumber, String nationality) { }
}
