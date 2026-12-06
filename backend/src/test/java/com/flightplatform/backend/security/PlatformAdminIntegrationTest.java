package com.flightplatform.backend.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.flightplatform.backend.entity.Airline;
import com.flightplatform.backend.entity.User;
import com.flightplatform.backend.entity.UserRole;
import com.flightplatform.backend.service.AirlineService;
import com.flightplatform.backend.service.UserService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import java.util.Map;
import java.util.UUID;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class PlatformAdminIntegrationTest {
    private static final String PASSWORD = "ValidPlatformPassword123!";
    @Autowired MockMvc mvc;
    @Autowired UserService userService;
    @Autowired AirlineService airlineService;
    private final ObjectMapper mapper = new ObjectMapper();

    @Test
    void platformAdminHasGlobalDashboardAndDirectoryAccessWhileOtherRolesAreDenied() throws Exception {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        Airline airline = airlineService.create(airline("Platform test " + suffix, "PA" + suffix.substring(0, 2)));
        User customer = userService.create(user("customer." + suffix, UserRole.CUSTOMER, null));
        User airlineAdmin = userService.create(user("airline." + suffix, UserRole.AIRLINE_ADMIN, airline));
        User platformAdmin = userService.create(user("platform." + suffix, UserRole.PLATFORM_ADMIN, null));

        String customerToken = login(customer.getEmail());
        String airlineToken = login(airlineAdmin.getEmail());
        String platformToken = login(platformAdmin.getEmail());

        mvc.perform(get("/api/v1/platform-admin/dashboard").header("Authorization", bearer(customerToken)))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/platform-admin/dashboard").header("Authorization", bearer(airlineToken)))
                .andExpect(status().isForbidden());

        mvc.perform(get("/api/v1/platform-admin/dashboard").header("Authorization", bearer(platformToken)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.users").isNumber())
                .andExpect(jsonPath("$.airlines").isNumber())
                .andExpect(jsonPath("$.completedRevenue").isArray());
        mvc.perform(get("/api/v1/users").header("Authorization", bearer(platformToken)))
                .andExpect(status().isOk());
        mvc.perform(get("/api/v1/platform-admin/flights").header("Authorization", bearer(platformToken)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.flights.content").isArray());
        mvc.perform(get("/api/v1/platform-admin/bookings").header("Authorization", bearer(platformToken)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.content").isArray());
    }

    @Test
    void suspendingAnAccountInvalidatesItsAlreadyIssuedJwt() throws Exception {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        User customer = userService.create(user("suspend." + suffix, UserRole.CUSTOMER, null));
        User platformAdmin = userService.create(user("admin." + suffix, UserRole.PLATFORM_ADMIN, null));
        String customerToken = login(customer.getEmail());
        String adminToken = login(platformAdmin.getEmail());

        Map<String, Object> update = Map.of("firstName", customer.getFirstName(), "lastName", customer.getLastName(),
                "email", customer.getEmail(), "role", "CUSTOMER", "active", false);
        mvc.perform(put("/api/v1/users/{id}", customer.getId()).header("Authorization", bearer(adminToken))
                        .contentType(MediaType.APPLICATION_JSON).content(mapper.writeValueAsString(update)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.active").value(false));

        mvc.perform(get("/api/v1/bookings").header("Authorization", bearer(customerToken)))
                .andExpect(status().isUnauthorized());
    }

    private String login(String email) throws Exception {
        String body = mapper.writeValueAsString(Map.of("email", email, "password", PASSWORD));
        String response = mvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return com.jayway.jsonpath.JsonPath.read(response, "$.accessToken");
    }

    private User user(String emailPrefix, UserRole role, Airline airline) {
        User user = new User(); user.setFirstName("Platform"); user.setLastName("Test");
        user.setEmail(emailPrefix + "@example.test"); user.setPassword(PASSWORD); user.setRole(role); user.setAirline(airline);
        return user;
    }

    private Airline airline(String name, String code) {
        Airline airline = new Airline(); airline.setName(name); airline.setCode(code); airline.setCountry("Romania");
        return airline;
    }

    private static String bearer(String token) { return "Bearer " + token; }
}
