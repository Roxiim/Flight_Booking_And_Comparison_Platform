package com.flightplatform.backend.service.checkin;

import com.fasterxml.jackson.databind.JsonNode;
import com.flightplatform.backend.entity.*;
import com.flightplatform.backend.repository.BoardingPassRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;

import java.util.*;
import java.util.concurrent.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

/**
 * Check-in phase 2, §8: real threads, each request in its own transaction (not @Transactional). The flight lock
 * serialises carts, payments and completions of the same itinerary.
 */
@SpringBootTest
@AutoConfigureMockMvc
class CheckinConcurrencyIntegrationTest extends CheckinTestSupport {
    @Autowired BoardingPassRepository boardingPassRepository;

    private record Ready(Booking booking, String token, long checkinId) { }

    private Ready ready(Trip trip, int passengers) throws Exception {
        User customer = user(UserRole.CUSTOMER);
        String token = login(customer);
        Booking booking = confirmedBooking(customer, passengers, trip);
        long id = start(token, booking, trip);
        confirmAll(token, id, booking, false);
        return new Ready(booking, token, id);
    }

    private <T> List<T> race(List<Callable<T>> tasks) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(tasks.size());
        CountDownLatch go = new CountDownLatch(1);
        try {
            List<Future<T>> futures = new ArrayList<>();
            for (Callable<T> task : tasks) futures.add(pool.submit(() -> { go.await(); return task.call(); }));
            go.countDown();
            List<T> results = new ArrayList<>();
            for (Future<T> future : futures) results.add(future.get(60, TimeUnit.SECONDS));
            return results;
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void twoTravellersChoosingTheSameSeatAtOnceGetItOnlyOnce() throws Exception {
        Trip trip = trip(airport("RO"), airport("RO"), 20, 6);
        Ready first = ready(trip, 1), second = ready(trip, 1);
        Long seat = seatId(trip, "6C");
        List<Integer> statuses = race(List.of(first, second).stream().<Callable<Integer>>map(r -> () ->
                call(put("/api/v1/checkins/{id}/cart", r.checkinId()), r.token(), Map.of("seats", List.of(Map.of(
                        "passengerId", passengersOf(r.booking()).getFirst().getId(), "segmentId", trip.segment(0).getId(),
                        "aircraftSeatId", seat)), "addons", List.of()))
                        .andReturn().getResponse().getStatus()).toList());
        assertEquals(List.of(200, 409), statuses.stream().sorted().toList());
        assertEquals(1, bookingSeatRepository.findByFlightSegment_Id(trip.segment(0).getId()).size());
    }

    @Test
    void aDoubleClickOnPayCreatesOnePayment() throws Exception {
        Trip trip = trip(airport("RO"), airport("RO"), 20, 6);
        Ready r = ready(trip, 1);
        JsonNode cart = read(call(put("/api/v1/checkins/{id}/cart", r.checkinId()), r.token(), Map.of("seats", List.of(Map.of(
                "passengerId", passengersOf(r.booking()).getFirst().getId(), "segmentId", trip.segment(0).getId(),
                "aircraftSeatId", seatId(trip, "1F"))), "addons", List.of())));
        Map<String, Object> pay = Map.of("orderId", cart.get("orderId").asLong(), "paymentMethod", "CARD", "successful", true, "idempotencyKey", "double-click");
        List<String> paymentIds = race(List.<Callable<String>>of(
                () -> read(call(post("/api/v1/checkins/{id}/payment", r.checkinId()), r.token(), pay)).get("paymentId").asText(),
                () -> read(call(post("/api/v1/checkins/{id}/payment", r.checkinId()), r.token(), pay)).get("paymentId").asText()));
        assertEquals(paymentIds.get(0), paymentIds.get(1));
        assertEquals(1, paymentRepository.findByBooking_Id(r.booking().getId()).stream().filter(p -> p.getCheckinOrder() != null).count());
    }

    @Test
    void boardingSequenceNumbersStayUniqueWhenSeveralBookingsCompleteAtOnce() throws Exception {
        Trip trip = trip(airport("RO"), airport("RO"), 20, 6);
        List<Ready> bookings = new ArrayList<>();
        for (int i = 0; i < 4; i++) bookings.add(ready(trip, 2));
        List<Integer> statuses = race(bookings.stream().<Callable<Integer>>map(r -> () ->
                call(post("/api/v1/checkins/{id}/complete", r.checkinId()), r.token(), declarations()).andReturn().getResponse().getStatus()).toList());
        assertEquals(List.of(200, 200, 200, 200), statuses);
        List<Integer> sequences = boardingPassRepository.findAll().stream()
                .filter(pass -> pass.getFlightSegment().getId().equals(trip.segment(0).getId()))
                .map(BoardingPass::getSequenceNumber).sorted().toList();
        assertEquals(List.of(1, 2, 3, 4, 5, 6, 7, 8), sequences);
        Set<Long> seats = new HashSet<>();
        bookingSeatRepository.findByFlightSegment_Id(trip.segment(0).getId()).forEach(seat -> assertTrue(seats.add(seat.getAircraftSeat().getId())));
        assertEquals(8, seats.size(), "every automatic seat is different");
    }
}
