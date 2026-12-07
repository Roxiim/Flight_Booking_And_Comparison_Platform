package com.flightplatform.backend.security;

import com.flightplatform.backend.repository.UserRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.ProviderManager;
import org.springframework.security.authentication.dao.DaoAuthenticationProvider;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.oauth2.server.resource.InvalidBearerTokenException;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;
import com.nimbusds.jose.jwk.source.ImmutableSecret;
import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;
import java.util.Base64;

import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.beans.factory.annotation.Value;
import java.util.Arrays;
import java.util.List;

@Configuration
public class SecurityConfig {
    @Bean
    CorsConfigurationSource corsConfigurationSource(
            @Value("${app.cors.allowed-origins:http://localhost:5173}") String configuredOrigins) {
        CorsConfiguration configuration = new CorsConfiguration();
        configuration.setAllowedOrigins(Arrays.stream(configuredOrigins.split(","))
                .map(String::trim).filter(origin -> !origin.isEmpty()).toList());
        configuration.setAllowedMethods(List.of("GET", "POST", "PUT", "DELETE", "OPTIONS"));
        configuration.setAllowedHeaders(List.of("Authorization", "Content-Type", "Accept"));
        configuration.setExposedHeaders(List.of("Location"));
        configuration.setAllowCredentials(false);

        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/api/**", configuration);
        return source;
    }

    @Bean
    SecretKey jwtSecretKey(@Value("${security.jwt.secret-base64}") String secretBase64) {
        byte[] key = Base64.getDecoder().decode(secretBase64);
        if (key.length < 32) throw new IllegalStateException("JWT_SECRET_BASE64 must decode to at least 32 bytes");
        return new SecretKeySpec(key, "HmacSHA256");
    }

    @Bean
    JwtEncoder jwtEncoder(SecretKey key) {
        return new NimbusJwtEncoder(new ImmutableSecret<>(key));
    }

    @Bean
    JwtDecoder jwtDecoder(SecretKey key, @Value("${spring.application.name:flight-booking-platform}") String issuer) {
        NimbusJwtDecoder decoder = NimbusJwtDecoder.withSecretKey(key).macAlgorithm(MacAlgorithm.HS256).build();
        decoder.setJwtValidator(JwtValidators.createDefaultWithIssuer(issuer));
        return decoder;
    }

    @Bean
    UserDetailsService userDetailsService(UserRepository users) {
        return email -> users.findByEmailIgnoreCase(email.trim())
                .map(user -> User.withUsername(user.getEmail())
                        .password(user.getPassword())
                        .authorities("ROLE_" + user.getRole().name())
                        .disabled(Boolean.FALSE.equals(user.getActive()))
                        .build())
                .orElseThrow(() -> new UsernameNotFoundException("Invalid email or password"));
    }

    @Bean
    AuthenticationManager authenticationManager(UserDetailsService userDetailsService, Pbkdf2PasswordEncoder encoder) {
        DaoAuthenticationProvider provider = new DaoAuthenticationProvider(userDetailsService);
        provider.setPasswordEncoder(encoder);
        return new ProviderManager(provider);
    }

    @Bean
    JwtAuthenticationConverter jwtAuthenticationConverter(UserRepository users) {
        JwtAuthenticationConverter converter = new JwtAuthenticationConverter();
        converter.setJwtGrantedAuthoritiesConverter(jwt -> users.findByEmailIgnoreCase(jwt.getSubject())
                .filter(user -> !Boolean.FALSE.equals(user.getActive()))
                .map(user -> java.util.List.of((GrantedAuthority) new SimpleGrantedAuthority("ROLE_" + user.getRole().name())))
                .orElseThrow(() -> new InvalidBearerTokenException("Account is inactive or no longer exists")));
        return converter;
    }

    @Bean
    SecurityFilterChain securityFilterChain(HttpSecurity http, JwtAuthenticationConverter jwtConverter) throws Exception {
        return http
                .csrf(csrf -> csrf.disable())
                .cors(org.springframework.security.config.Customizer.withDefaults())
                .sessionManagement(session -> session.sessionCreationPolicy(org.springframework.security.config.http.SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers("/api/health", "/api/v1/auth/**", "/swagger-ui/**", "/v3/api-docs/**").permitAll()
                        // Monitoring: health and info are public, metrics and Prometheus only for the platform admin,
                        // every other actuator path stays closed (also when a separate management port is used).
                        .requestMatchers(HttpMethod.GET, "/actuator/health", "/actuator/health/**", "/actuator/info").permitAll()
                        .requestMatchers(HttpMethod.GET, "/actuator/metrics", "/actuator/metrics/**", "/actuator/prometheus").hasRole("PLATFORM_ADMIN")
                        .requestMatchers("/actuator", "/actuator/**").denyAll()
                        // D15: per-flight seat maps (/flights/{id}/segments/{sid}/seats) stay public; the fleet does not.
                        // A-12: a single fare is public, like /flights/{id}/fares.
                        .requestMatchers(HttpMethod.GET,
                                "/api/v1/flights/**", "/api/v1/airports/**", "/api/v1/airlines/**",
                                "/api/v1/services/**", "/api/v1/addons/**", "/api/v1/flight-fares/*").permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/v1/aircraft/**").hasAnyRole("AIRLINE_ADMIN", "PLATFORM_ADMIN")
                        .requestMatchers(HttpMethod.POST, "/api/v1/flights/recommendations").permitAll()
                        .requestMatchers(HttpMethod.POST, "/api/v1/bookings").hasRole("CUSTOMER")
                        // D9: the platform admin may read customer resources; only the customer may change them.
                        .requestMatchers(HttpMethod.GET, "/api/v1/bookings/**", "/api/v1/booking-flights/**", "/api/v1/booking-seats/**",
                                "/api/v1/payments/**", "/api/v1/passengers/**").hasAnyRole("CUSTOMER", "PLATFORM_ADMIN")
                        .requestMatchers("/api/v1/bookings/**", "/api/v1/booking-flights/**", "/api/v1/booking-seats/**",
                                "/api/v1/payments/**", "/api/v1/passengers/**").hasRole("CUSTOMER")
                        // Online check-in: the holder does it; the platform admin may read boarding passes (ownership in the controller).
                        .requestMatchers(HttpMethod.GET, "/api/v1/checkins/*/boarding-passes").hasAnyRole("CUSTOMER", "PLATFORM_ADMIN")
                        .requestMatchers("/api/v1/checkins/**").hasRole("CUSTOMER")
                        // T-D2: every signed-in user manages their own profile; the rest of /users stays platform-admin only.
                        .requestMatchers("/api/v1/users/me").authenticated()
                        .requestMatchers("/api/v1/users/**", "/api/v1/airlines/**", "/api/v1/airports/**",
                                "/api/v1/addons/**", "/api/v1/services/**").hasRole("PLATFORM_ADMIN")
                        // DA-7: the generic inventory writes are platform-admin only; airline admins use /airline-admin/**.
                        .requestMatchers(HttpMethod.POST, "/api/v1/flights/**", "/api/v1/aircraft/**",
                                "/api/v1/flight-fares/**", "/api/v1/aircraft-seats/**").hasRole("PLATFORM_ADMIN")
                        .requestMatchers(HttpMethod.PUT, "/api/v1/flights/**", "/api/v1/aircraft/**",
                                "/api/v1/flight-fares/**", "/api/v1/aircraft-seats/**").hasRole("PLATFORM_ADMIN")
                        .requestMatchers(HttpMethod.DELETE, "/api/v1/flights/**", "/api/v1/aircraft/**",
                                "/api/v1/flight-fares/**", "/api/v1/aircraft-seats/**").hasRole("PLATFORM_ADMIN")
                        .requestMatchers("/api/v1/airline-admin/**").hasRole("AIRLINE_ADMIN")
                        .requestMatchers("/api/v1/platform-admin/**").hasRole("PLATFORM_ADMIN")
                        .anyRequest().authenticated())
                .oauth2ResourceServer(oauth -> oauth.jwt(jwt -> jwt.jwtAuthenticationConverter(jwtConverter)))
                .httpBasic(basic -> basic.disable())
                .formLogin(form -> form.disable())
                .build();
    }
}
