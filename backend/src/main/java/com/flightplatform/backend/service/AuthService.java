package com.flightplatform.backend.service;

import com.flightplatform.backend.dto.AuthDtos;
import com.flightplatform.backend.dto.DtoMapper;
import com.flightplatform.backend.entity.User;
import com.flightplatform.backend.entity.UserRole;
import com.flightplatform.backend.exception.ResourceNotFoundException;
import com.flightplatform.backend.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Locale;

@Service
@RequiredArgsConstructor
public class AuthService {
    private static final long TOKEN_TTL_MINUTES = 30;
    private final AuthenticationManager authenticationManager;
    private final JwtEncoder jwtEncoder;
    private final UserRepository userRepository;
    private final UserService userService;

    @Value("${spring.application.name:flight-booking-platform}")
    private String issuer;

    @Transactional
    public AuthDtos.TokenResponse register(AuthDtos.RegisterRequest request) {
        User user = new User();
        user.setFirstName(request.firstName());
        user.setLastName(request.lastName());
        user.setEmail(request.email());
        user.setPassword(request.password());
        user.setPhoneNumber(request.phoneNumber());
        user.setRole(UserRole.CUSTOMER);
        User created = userService.create(user);
        return issueToken(created);
    }

    @Transactional(readOnly = true)
    public AuthDtos.TokenResponse login(AuthDtos.LoginRequest request) {
        String email = request.email().trim().toLowerCase(Locale.ROOT);
        authenticationManager.authenticate(new UsernamePasswordAuthenticationToken(email, request.password()));
        User user = userRepository.findByEmailIgnoreCase(email)
                .orElseThrow(() -> new ResourceNotFoundException("User not found"));
        return issueToken(user);
    }

    /** Fresh access token for a user, e.g. after a profile change of the email (the JWT subject). */
    public AuthDtos.TokenResponse issueTokenFor(User user) { return issueToken(user); }

    private AuthDtos.TokenResponse issueToken(User user) {
        Instant now = Instant.now();
        Instant expiresAt = now.plus(TOKEN_TTL_MINUTES, ChronoUnit.MINUTES);
        JwtClaimsSet.Builder claims = JwtClaimsSet.builder()
                .issuer(issuer)
                .issuedAt(now)
                .expiresAt(expiresAt)
                .subject(user.getEmail())
                .claim("uid", user.getId())
                .claim("roles", List.of(user.getRole().name()));
        if (user.getAirline() != null) claims.claim("airlineId", user.getAirline().getId());
        JwsHeader header = JwsHeader.with(MacAlgorithm.HS256).build();
        String token = jwtEncoder.encode(JwtEncoderParameters.from(header, claims.build())).getTokenValue();
        return new AuthDtos.TokenResponse(token, "Bearer", ChronoUnit.SECONDS.between(now, expiresAt), DtoMapper.user(user));
    }
}
