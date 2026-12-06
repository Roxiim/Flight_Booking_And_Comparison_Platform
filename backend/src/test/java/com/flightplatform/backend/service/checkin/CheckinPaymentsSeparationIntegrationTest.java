package com.flightplatform.backend.service.checkin;

import com.fasterxml.jackson.databind.JsonNode;
import com.flightplatform.backend.entity.*;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** §3.6: check-in payments share the payments table but never stand for the ticket payment of the booking. */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class CheckinPaymentsSeparationIntegrationTest extends CheckinTestSupport {

    @Test
    void aFailedCheckInPaymentDoesNotChangeTheTicketPaymentStatusSeenByTheAirline() throws Exception {
        Trip trip = trip(airport("RO"), airport("RO"), 20, 6);
        User customer = user(UserRole.CUSTOMER);
        String token = login(customer);
        Booking booking = confirmedBooking(customer, 1, trip);
        long id = start(token, booking, trip);
        JsonNode cart = read(call(put("/api/v1/checkins/{id}/cart", id), token, Map.of("seats", List.of(Map.of(
                "passengerId", passengersOf(booking).getFirst().getId(), "segmentId", trip.segment(0).getId(),
                "aircraftSeatId", seatId(trip, "1A"))), "addons", List.of())));
        call(post("/api/v1/checkins/{id}/payment", id), token, Map.of("orderId", cart.get("orderId").asLong(), "paymentMethod", "CARD",
                "successful", false, "idempotencyKey", "sep-1")).andExpect(status().isOk());

        User admin = new User(); admin.setFirstName("Airline"); admin.setLastName("Admin"); admin.setEmail("ci-aa-" + UUID.randomUUID() + "@example.com");
        admin.setPassword(PASSWORD); admin.setRole(UserRole.AIRLINE_ADMIN); admin.setAirline(trip.flight().getAirline());
        String adminToken = login(userService.create(admin));

        call(get("/api/v1/airline-admin/bookings/{id}", booking.getId()), adminToken, null)
                .andExpect(status().isOk()).andExpect(jsonPath("$.booking.paymentStatus").value("COMPLETED"));
        call(get("/api/v1/airline-admin/bookings").param("paymentStatus", "FAILED"), adminToken, null)
                .andExpect(status().isOk()).andExpect(jsonPath("$.bookings.totalElements").value(0));
        call(get("/api/v1/airline-admin/manifest").param("flightId", String.valueOf(trip.flight().getId())), adminToken, null)
                .andExpect(status().isOk()).andExpect(jsonPath("$.passengers.content[0].paymentStatus").value("COMPLETED"));
    }
}
