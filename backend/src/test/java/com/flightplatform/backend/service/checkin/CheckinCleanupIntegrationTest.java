package com.flightplatform.backend.service.checkin;

import com.fasterxml.jackson.databind.JsonNode;
import com.flightplatform.backend.entity.*;
import com.flightplatform.backend.repository.CheckinOrderRepository;
import com.flightplatform.backend.repository.CheckinRepository;
import com.flightplatform.backend.service.BookingExpirationJob;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Check-in phase 2, §8: the periodic job deletes expired seat holds, discards expired carts and abandons idle sessions. */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class CheckinCleanupIntegrationTest extends CheckinTestSupport {
    @Autowired BookingExpirationJob job;
    @Autowired CheckinRepository checkinRepository;
    @Autowired CheckinOrderRepository orderRepository;

    @Test
    void theExpirationJobEndsExpiredHoldsCartsAndSessions() throws Exception {
        Trip trip = trip(airport("RO"), airport("RO"), 20, 6);
        User customer = user(UserRole.CUSTOMER);
        String token = login(customer);
        LocalDateTime past = LocalDateTime.now().minusMinutes(1);

        // A cart whose hold has passed (the session itself is still active).
        Booking withCart = confirmedBooking(customer, 1, trip);
        long cartSession = start(token, withCart, trip);
        JsonNode cart = read(call(put("/api/v1/checkins/{id}/cart", cartSession), token, Map.of("seats", List.of(Map.of(
                "passengerId", passengersOf(withCart).getFirst().getId(), "segmentId", trip.segment(0).getId(),
                "aircraftSeatId", seatId(trip, "5A"))), "addons", List.of())).andExpect(status().isOk()));
        CheckinOrder order = orderRepository.findById(cart.get("orderId").asLong()).orElseThrow();
        order.setHoldsExpireAt(past);
        bookingSeatRepository.findByBookingFlight_Booking_Id(withCart.getId()).forEach(seat -> seat.setHeldUntil(past));

        // A session nobody touched for longer than checkin.session-minutes.
        Booking idle = confirmedBooking(customer, 1, trip);
        long idleSession = start(token, idle, trip);
        checkinRepository.findById(idleSession).orElseThrow().setExpiresAt(past);
        checkinRepository.flush();

        job.expireOverdueReservations();

        assertTrue(bookingSeatRepository.findByBookingFlight_Booking_Id(withCart.getId()).isEmpty());
        assertEquals(CheckinOrderStatus.DISCARDED, orderRepository.findById(order.getId()).orElseThrow().getStatus());
        assertEquals(CheckinStatus.IN_PROGRESS, checkinRepository.findById(cartSession).orElseThrow().getStatus());
        assertEquals(CheckinStatus.ABANDONED, checkinRepository.findById(idleSession).orElseThrow().getStatus());
    }
}
