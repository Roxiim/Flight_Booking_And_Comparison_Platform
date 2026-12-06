package com.flightplatform.backend.dto;

import com.flightplatform.backend.entity.UserRole;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.LocalDateTime;

public final class UserDtos {
    private UserDtos() { }
    public record CreateRequest(@NotBlank @Size(max = 100) String firstName,
                               @NotBlank @Size(max = 100) String lastName,
                               @NotBlank @Email @Size(max = 150) String email,
                               @NotBlank @Size(min = 12, max = 128) String password,
                               @Size(max = 20) String phoneNumber,
                               @NotNull UserRole role,
                               Long airlineId,
                               Boolean active) { }
    public record UpdateRequest(@NotBlank @Size(max = 100) String firstName,
                                @NotBlank @Size(max = 100) String lastName,
                                @NotBlank @Email @Size(max = 150) String email,
                                @Size(max = 128) String password,
                                @Size(max = 20) String phoneNumber,
                                @NotNull UserRole role,
                                Long airlineId,
                                Boolean active) { }
    /** T-D2: what a user may change on their own profile; role, airline and status are not part of it. */
    public record ProfileUpdateRequest(@NotBlank @Size(max = 100) String firstName,
                                       @NotBlank @Size(max = 100) String lastName,
                                       @NotBlank @Email @Size(max = 150) String email,
                                       @Size(max = 20) String phoneNumber,
                                       @Size(max = 128) String currentPassword,
                                       @Size(max = 128) String newPassword) { }
    public record Response(Long id, String firstName, String lastName, String email, String phoneNumber,
                           UserRole role, Long airlineId, Boolean active, LocalDateTime createdAt, LocalDateTime updatedAt) { }
}
