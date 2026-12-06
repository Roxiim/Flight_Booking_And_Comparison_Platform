package com.flightplatform.backend;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.MockMvc;
import com.flightplatform.backend.entity.Airline;
import com.flightplatform.backend.entity.User;
import com.flightplatform.backend.entity.UserRole;
import com.flightplatform.backend.service.AirlineService;
import com.flightplatform.backend.service.UserService;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class BackendApplicationTests {
	@Autowired MockMvc mvc;
	@Autowired UserService userService;
	@Autowired AirlineService airlineService;

	@Test
	void contextLoads() {
	}

	@Test
	void registrationIssuesTokenAndCustomerCannotReadAdminUserDirectory() throws Exception {
		String response = mvc.perform(post("/api/v1/auth/register")
				.contentType("application/json")
				.content("""
					{"firstName":"Security","lastName":"Test","email":"security.test@example.com","password":"StrongPassword123!"}
					"""))
			.andExpect(status().isCreated())
			.andExpect(jsonPath("$.tokenType").value("Bearer"))
			.andReturn().getResponse().getContentAsString();
		String token = com.jayway.jsonpath.JsonPath.read(response, "$.accessToken");
		mvc.perform(post("/api/v1/auth/login")
				.contentType("application/json")
				.content("""
					{"email":"security.test@example.com","password":"StrongPassword123!"}
					"""))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.accessToken").isNotEmpty());
		mvc.perform(get("/api/v1/users").header("Authorization", "Bearer " + token))
			.andExpect(status().isForbidden());
	}

	@Test
	void adminEndpointsRequireAuthentication() throws Exception {
		mvc.perform(get("/api/v1/users")).andExpect(status().isUnauthorized());
	}

	@Test
	void airlineAdminCanCreateAircraftOnlyForTheirOwnAirline() throws Exception {
		Airline airline = new Airline();
		airline.setName("Security Test Airline"); airline.setCode("ST"); airline.setCountry("Romania");
		airline = airlineService.create(airline);
		User admin = new User();
		admin.setFirstName("Airline"); admin.setLastName("Admin"); admin.setEmail("security.airline@example.com");
		admin.setPassword("StrongPassword123!"); admin.setRole(UserRole.AIRLINE_ADMIN); admin.setAirline(airline);
		userService.create(admin);
		String login = mvc.perform(post("/api/v1/auth/login").contentType("application/json")
				.content("""
					{"email":"security.airline@example.com","password":"StrongPassword123!"}
					"""))
			.andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
		String token = com.jayway.jsonpath.JsonPath.read(login, "$.accessToken");
		// DA-7 (audit 03): airline admins create aircraft through /airline-admin/aircraft; the airline comes from the account.
		mvc.perform(post("/api/v1/airline-admin/aircraft").header("Authorization", "Bearer " + token)
				.contentType("application/json").content("{\"model\":\"A320\",\"registrationNumber\":\"ST-001\",\"totalSeats\":120}"))
			.andExpect(status().isCreated())
			.andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.aircraft.airlineId").value(airline.getId()));
		String otherAirlineBody = "{\"airlineId\":" + (airline.getId() + 1) + ",\"model\":\"A320\",\"registrationNumber\":\"ST-002\",\"totalSeats\":120}";
		mvc.perform(post("/api/v1/aircraft").header("Authorization", "Bearer " + token)
				.contentType("application/json").content(otherAirlineBody))
			.andExpect(status().isForbidden());
	}

}
