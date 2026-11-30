package com.flightplatform.backend.controller;

import com.flightplatform.backend.exception.ResourceNotFoundException;
import com.flightplatform.backend.service.FlightFareService;
import com.flightplatform.backend.service.FlightService;
import com.flightplatform.backend.service.FlightSearchService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.security.test.context.support.WithMockUser;
import com.flightplatform.backend.security.AuthorizationService;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@WebMvcTest(controllers = FlightController.class)
@AutoConfigureMockMvc(addFilters = false)
class FlightControllerTest {
 @Autowired MockMvc mvc;
 @MockitoBean FlightService flightService;
 @MockitoBean FlightSearchService flightSearchService;
 @MockitoBean FlightFareService fareService;
 @MockitoBean AuthorizationService authorization;

 @WithMockUser(roles = "AIRLINE_ADMIN")
 @Test void invalidFlightRequestReturnsFieldErrorsWithoutCallingService() throws Exception {
  mvc.perform(post("/api/v1/flights").contentType("application/json").content("{\"segments\":[{\"sequenceNumber\":1}]}"))
    .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
    .andExpect(jsonPath("$.fieldErrors.length()").value(org.hamcrest.Matchers.greaterThan(0)));
  verifyNoInteractions(flightService);
 }

 @Test void missingFlightUsesConsistentNotFoundResponse() throws Exception {
  when(flightSearchService.getBookableItinerary(404L,1,null)).thenThrow(new ResourceNotFoundException("Flight",404L));
  mvc.perform(get("/api/v1/flights/404")).andExpect(status().isNotFound())
    .andExpect(jsonPath("$.code").value("RESOURCE_NOT_FOUND"))
    .andExpect(jsonPath("$.path").value("/api/v1/flights/404"))
    .andExpect(content().string(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString("stackTrace"))));
 }
}
