package com.flightplatform.backend.controller;

import com.flightplatform.backend.dto.AuthDtos;
import com.flightplatform.backend.dto.DtoMapper;
import com.flightplatform.backend.dto.UserDtos;
import com.flightplatform.backend.security.AuthorizationService;
import com.flightplatform.backend.service.AuthService;
import com.flightplatform.backend.service.UserService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

/** T-D2: the signed-in user's own profile. The identity always comes from the JWT, never from the request. */
@RestController
@RequestMapping("/api/v1/users/me")
@RequiredArgsConstructor
public class ProfileController {
    private final UserService userService;
    private final AuthService authService;
    private final AuthorizationService authorization;

    @GetMapping
    public UserDtos.Response me() {
        return DtoMapper.user(userService.getById(authorization.currentUserId()));
    }

    /** Returns a fresh token: after an email change the old token (subject = old email) is no longer accepted. */
    @PutMapping
    public AuthDtos.TokenResponse update(@Valid @RequestBody UserDtos.ProfileUpdateRequest request) {
        return authService.issueTokenFor(userService.updateOwnProfile(authorization.currentUserId(), request));
    }
}
