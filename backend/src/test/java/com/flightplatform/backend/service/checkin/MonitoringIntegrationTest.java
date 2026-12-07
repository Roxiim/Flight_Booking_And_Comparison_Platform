package com.flightplatform.backend.service.checkin;

import com.fasterxml.jackson.databind.JsonNode;
import com.flightplatform.backend.entity.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * Basic monitoring: Actuator exposes only health and info publicly, metrics and prometheus to the platform admin, nothing
 * else; every response carries a request id that also appears in the logs; the logs never contain passwords, tokens,
 * travel document numbers or QR codes. Lives next to the check-in fixtures to reuse their real flows.
 */
@SpringBootTest
// No MockMvc request dumps in the captured output: they print test request bodies (with test passwords), not application logs.
@AutoConfigureMockMvc(print = org.springframework.boot.webmvc.test.autoconfigure.MockMvcPrint.NONE)
@Transactional
@ExtendWith(OutputCaptureExtension.class)
class MonitoringIntegrationTest extends CheckinTestSupport {

    private String airlineAdminToken() throws Exception {
        User admin = new User(); admin.setFirstName("Airline"); admin.setLastName("Admin");
        admin.setEmail("mon-aa-" + UUID.randomUUID() + "@example.com"); admin.setPassword(PASSWORD);
        admin.setRole(UserRole.AIRLINE_ADMIN); admin.setAirline(airline());
        return login(userService.create(admin));
    }

    private int statusOf(String path, String token) throws Exception {
        var request = get(path);
        if (token != null) request.header("Authorization", token);
        return mvc.perform(request).andReturn().getResponse().getStatus();
    }

    @Test
    void healthAndInfoArePublicAndHealthReportsTheDatabase() throws Exception {
        String body = mvc.perform(get("/actuator/health")).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"))
                .andExpect(jsonPath("$.components.db.status").value("UP"))
                .andReturn().getResponse().getContentAsString();
        assertThat(json.readTree(body).at("/components/db/details").isMissingNode())
                .as("anonymous callers see the database status, not its details").isTrue();
        mvc.perform(get("/actuator/health").header("Authorization", login(user(UserRole.PLATFORM_ADMIN))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.components.db.details.database").exists());
        mvc.perform(get("/actuator/info")).andExpect(status().isOk())
                .andExpect(jsonPath("$.app.name").value("flight-booking-platform"));
    }

    @Test
    void metricsAndPrometheusAreForThePlatformAdminOnly() throws Exception {
        String customer = login(user(UserRole.CUSTOMER));
        String airlineAdmin = airlineAdminToken();
        String platformAdmin = login(user(UserRole.PLATFORM_ADMIN));
        for (String path : List.of("/actuator/metrics", "/actuator/metrics/jvm.memory.used", "/actuator/prometheus")) {
            assertThat(statusOf(path, null)).as("anonymous " + path).isEqualTo(401);
            assertThat(statusOf(path, customer)).as("customer " + path).isEqualTo(403);
            assertThat(statusOf(path, airlineAdmin)).as("airline admin " + path).isEqualTo(403);
            assertThat(statusOf(path, platformAdmin)).as("platform admin " + path).isEqualTo(200);
        }
        String scrape = mvc.perform(get("/actuator/prometheus").header("Authorization", platformAdmin))
                .andReturn().getResponse().getContentAsString();
        assertThat(scrape).contains("jvm_memory_used_bytes").contains("http_server_requests");
    }

    @Test
    void noOtherManagementEndpointIsReachableByAnyone() throws Exception {
        String customer = login(user(UserRole.CUSTOMER));
        String airlineAdmin = airlineAdminToken();
        String platformAdmin = login(user(UserRole.PLATFORM_ADMIN));
        for (String path : List.of("/actuator", "/actuator/env", "/actuator/beans", "/actuator/configprops", "/actuator/loggers",
                "/actuator/heapdump", "/actuator/threaddump", "/actuator/mappings", "/actuator/scheduledtasks")) {
            for (String token : java.util.Arrays.asList(null, customer, airlineAdmin, platformAdmin)) {
                assertThat(statusOf(path, token)).as(path + " must stay closed").isIn(401, 403, 404);
            }
        }
    }

    @Test
    void everyResponseCarriesARequestIdThatAlsoAppearsInTheLogs(CapturedOutput output) throws Exception {
        String generated = mvc.perform(get("/api/health")).andExpect(status().isOk())
                .andReturn().getResponse().getHeader("X-Request-Id");
        assertThat(generated).matches("[0-9a-f-]{36}");
        mvc.perform(get("/api/v1/airports").header("X-Request-Id", "mon-req-42"))
                .andExpect(header().string("X-Request-Id", "mon-req-42"));
        mvc.perform(get("/api/v1/bookings").header("X-Request-Id", "mon-req-401"))
                .andExpect(status().isUnauthorized()).andExpect(header().string("X-Request-Id", "mon-req-401"));
        String unsafe = mvc.perform(get("/api/health").header("X-Request-Id", "bad id\r\nInjected: 1"))
                .andReturn().getResponse().getHeader("X-Request-Id");
        assertThat(unsafe).as("an unsafe client id is replaced").matches("[0-9a-f-]{36}");
        assertThat(output.getAll()).contains("mon-req-42").contains("mon-req-401").contains("GET /api/v1/airports")
                .doesNotContain("Injected");
    }

    @Test
    void theLogsContainNoPasswordsTokensDocumentNumbersOrQrCodes(CapturedOutput output) throws Exception {
        String email = "mon-" + UUID.randomUUID() + "@example.com";
        String secretPassword = "Sup3rSecret!Pass";
        mvc.perform(post("/api/v1/auth/register").contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(Map.of(
                "firstName", "Log", "lastName", "Check", "email", email, "password", secretPassword))))
                .andExpect(status().is2xxSuccessful());
        mvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("email", email, "password", "WrongPassword!9"))))
                .andExpect(status().is4xxClientError());
        String jwt = json.readTree(mvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("email", email, "password", secretPassword))))
                .andReturn().getResponse().getContentAsString()).get("accessToken").asText();
        mvc.perform(get("/api/v1/bookings").header("Authorization", "Bearer " + jwt + "tampered"))
                .andExpect(status().isUnauthorized());

        Trip trip = trip(airport("RO"), airport("FR"), 20, 6);
        User customer = user(UserRole.CUSTOMER);
        String token = login(customer);
        Booking booking = confirmedBooking(customer, 1, trip);
        long checkin = start(token, booking, trip);
        Passenger passenger = passengersOf(booking).getFirst();
        call(put("/api/v1/checkins/{id}/passengers/{pid}", checkin, passenger.getId()), token, Map.of("confirmed", true,
                "document", Map.of("type", "PASSPORT", "number", "BADDOC", "nationality", "RO", "issuingCountry", "RO", "expiryDate", "2020-01-01")))
                .andExpect(status().is4xxClientError());
        confirmAll(token, checkin, booking, true);
        call(post("/api/v1/checkins/{id}/complete", checkin), token, declarations()).andExpect(status().isOk());
        JsonNode passes = read(call(get("/api/v1/checkins/{id}/boarding-passes", checkin), token, null).andExpect(status().isOk()));
        String qr = passes.get(0).get("qrPngDataUri").asText();

        String logs = output.getAll();
        assertThat(logs).as("the requests were logged").contains("POST /api/v1/auth/login");
        assertThat(logs).doesNotContain(secretPassword).doesNotContain("WrongPassword!9").doesNotContain(PASSWORD)
                .doesNotContain(jwt).doesNotContain(token.substring("Bearer ".length()))
                .doesNotContain("X1234567").doesNotContain("BADDOC").doesNotContain("AB1234567")
                .doesNotContain(qr.substring(0, 60)).doesNotContain("data:image/png");
    }
}
