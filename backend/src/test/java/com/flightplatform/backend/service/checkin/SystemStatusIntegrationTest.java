package com.flightplatform.backend.service.checkin;

import com.fasterxml.jackson.databind.JsonNode;
import com.flightplatform.backend.entity.User;
import com.flightplatform.backend.entity.UserRole;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** System status page: GET /api/v1/platform-admin/system-status aggregates Actuator/Micrometer data for the platform admin only. */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class SystemStatusIntegrationTest extends CheckinTestSupport {
    private static final String PATH = "/api/v1/platform-admin/system-status";

    private String airlineAdminToken() throws Exception {
        User admin = new User(); admin.setFirstName("Airline"); admin.setLastName("Admin");
        admin.setEmail("status-aa-" + UUID.randomUUID() + "@example.com"); admin.setPassword(PASSWORD);
        admin.setRole(UserRole.AIRLINE_ADMIN); admin.setAirline(airline());
        return login(userService.create(admin));
    }

    @Test
    void onlyThePlatformAdminMayReadTheSystemStatus() throws Exception {
        mvc.perform(get(PATH)).andExpect(status().isUnauthorized());
        mvc.perform(get(PATH).header("Authorization", login(user(UserRole.CUSTOMER)))).andExpect(status().isForbidden());
        mvc.perform(get(PATH).header("Authorization", airlineAdminToken())).andExpect(status().isForbidden());
        mvc.perform(get(PATH).header("Authorization", login(user(UserRole.PLATFORM_ADMIN)))).andExpect(status().isOk());
    }

    @Test
    void theStatusReportsHealthUptimeMemoryPoolRequestsAndVersion() throws Exception {
        String admin = login(user(UserRole.PLATFORM_ADMIN));
        mvc.perform(get("/api/v1/airports"));
        mvc.perform(get("/api/v1/does-not-exist").header("Authorization", admin));
        mvc.perform(get("/api/v1/bookings"));
        JsonNode body = read(mvc.perform(get(PATH).header("Authorization", admin)).andExpect(status().isOk()));

        assertThat(body.get("status").asText()).isEqualTo("UP");
        assertThat(body.get("database").asText()).isEqualTo("UP");
        assertThat(Instant.parse(body.get("measuredAt").asText())).isBeforeOrEqualTo(Instant.now());
        assertThat(body.get("uptimeSeconds").asLong()).isGreaterThanOrEqualTo(0);
        assertThat(body.at("/memory/usedBytes").asLong()).isPositive();
        assertThat(body.at("/memory/maxBytes").asLong()).isGreaterThanOrEqualTo(body.at("/memory/usedBytes").asLong());
        assertThat(body.at("/databasePool/active").isNumber()).isTrue();
        assertThat(body.at("/databasePool/max").asInt()).isPositive();
        assertThat(body.at("/httpRequests/total").asLong()).isGreaterThanOrEqualTo(3);
        assertThat(body.at("/httpRequests/meanMs").asDouble()).isPositive();
        assertThat(body.at("/httpRequests/maxMs").asDouble()).isGreaterThanOrEqualTo(body.at("/httpRequests/meanMs").asDouble());
        assertThat(body.at("/httpRequests/clientErrors").asLong()).as("the 404 and the 401").isGreaterThanOrEqualTo(2);
        assertThat(body.at("/httpRequests/serverErrors").isNumber()).isTrue();
        assertThat(body.get("version").asText()).isNotBlank();
    }

    @Test
    void theStatusContainsNoSensitiveData() throws Exception {
        String body = mvc.perform(get(PATH).header("Authorization", login(user(UserRole.PLATFORM_ADMIN))))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertThat(body).doesNotContainIgnoringCase("jdbc").doesNotContainIgnoringCase("h2:mem")
                .doesNotContain("flight_booking").doesNotContainIgnoringCase("password").doesNotContainIgnoringCase("secret")
                .doesNotContainIgnoringCase("username").doesNotContain("JWT").doesNotContain(":\\\\").doesNotContain("/Users/")
                .doesNotContain("Program Files").doesNotContainIgnoringCase("java.home").doesNotContainIgnoringCase("path");
        JsonNode json = this.json.readTree(body);
        assertThat(json.fieldNames()).toIterable().containsExactlyInAnyOrder(
                "status", "database", "measuredAt", "uptimeSeconds", "memory", "databasePool", "httpRequests", "version");
    }
}
