package com.flightplatform.backend.service.checkin;

import com.fasterxml.jackson.databind.JsonNode;
import com.flightplatform.backend.entity.*;
import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityManagerFactory;
import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Check-in phase 3, step 0: the booking list and the booking details carry a check-in summary per direction, computed
 * with {@link CheckinWindow} like {@code GET /bookings/{id}/checkin}, and loaded in batches (no queries per booking).
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class CheckinSummaryIntegrationTest extends CheckinTestSupport {
    @Autowired CheckinSummaryService summaryService;
    @Autowired EntityManager entityManager;
    @Autowired EntityManagerFactory entityManagerFactory;

    private static JsonNode bookingIn(JsonNode list, long id) {
        for (JsonNode booking : list) if (booking.get("id").asLong() == id) return booking;
        throw new AssertionError("booking " + id + " missing from the list");
    }

    @Test
    void theBookingListShowsTheCheckInOfEachDirectionLikeTheOverview() throws Exception {
        Airport otp = airport("RO"), cdg = airport("FR");
        Trip outbound = trip(otp, cdg, 20, 6), back = trip(cdg, otp, 24 * 10, 6);
        User customer = user(UserRole.CUSTOMER);
        String token = login(customer);
        Booking booking = confirmedBooking(customer, 1, List.of(outbound, back), Map.of());

        JsonNode summary = bookingIn(read(call(get("/api/v1/bookings"), token, null).andExpect(status().isOk())), booking.getId()).get("checkin");
        JsonNode overview = read(call(get("/api/v1/bookings/{id}/checkin", booking.getId()), token, null));
        assertEquals(2, summary.size());
        for (int i = 0; i < 2; i++) {
            for (String field : List.of("bookingFlightId", "direction", "status", "opensAt", "closesAt", "opensAtLocal", "closesAtLocal", "origin", "destination")) {
                assertEquals(overview.get(i).get(field), summary.get(i).get(field), field + " of direction " + i);
            }
            assertEquals(overview.get(i).get("blockedReason"), summary.get(i).get("blockedReason"));
        }
        assertEquals("OUTBOUND", summary.get(0).get("direction").asText());
        assertEquals("OPEN", summary.get(0).get("status").asText());
        assertEquals("NOT_OPEN", summary.get(1).get("status").asText());
        assertEquals("NOT_OPEN_YET", summary.get(1).get("blockedReason").asText());
    }

    @Test
    void theBookingDetailsShowTheSummaryAndItFollowsTheCheckIn() throws Exception {
        Trip trip = trip(airport("RO"), airport("RO"), 20, 6);
        User customer = user(UserRole.CUSTOMER);
        String token = login(customer);
        Booking booking = confirmedBooking(customer, 1, trip);
        long checkinId = start(token, booking, trip);

        JsonNode details = read(call(get("/api/v1/bookings/{id}", booking.getId()), token, null));
        assertEquals("IN_PROGRESS", details.get("booking").get("checkin").get(0).get("status").asText());
        assertEquals(checkinId, details.get("booking").get("checkin").get(0).get("checkinId").asLong());

        confirmAll(token, checkinId, booking, false);
        call(post("/api/v1/checkins/{id}/complete", checkinId), token, declarations()).andExpect(status().isOk());
        JsonNode after = bookingIn(read(call(get("/api/v1/bookings"), token, null)), booking.getId());
        assertEquals("COMPLETED", after.get("checkin").get(0).get("status").asText());
        assertEquals("CHECKED_IN", after.get("cancellationBlockedReason").asText());
    }

    @Test
    void aPendingBookingHasAClosedSummaryWithTheReason() throws Exception {
        Trip trip = trip(airport("RO"), airport("RO"), 20, 6);
        User customer = user(UserRole.CUSTOMER);
        String token = login(customer);
        Booking pending = bookingService.createBooking(customer.getId(), new com.flightplatform.backend.dto.BookingDtos.CreateRequest(
                List.of(traveller("Pending")), List.of(new com.flightplatform.backend.dto.BookingDtos.ItinerarySelection(
                        trip.flight().getId(), trip.fare().getId(), List.of(), List.of()))));
        JsonNode summary = bookingIn(read(call(get("/api/v1/bookings"), token, null)), pending.getId()).get("checkin");
        assertEquals("CLOSED", summary.get(0).get("status").asText());
        assertEquals("BOOKING_NOT_CONFIRMED", summary.get(0).get("blockedReason").asText());
    }

    @Test
    void theSummariesOfManyBookingsAreLoadedWithAFixedNumberOfQueries() {
        Airport otp = airport("RO"), cdg = airport("FR");
        Trip open = trip(otp, cdg, 20, 6), later = trip(cdg, otp, 24 * 5, 6);
        User customer = user(UserRole.CUSTOMER);
        List<Booking> bookings = new ArrayList<>();
        for (int i = 0; i < 6; i++) {
            bookings.add(confirmedBooking(customer, 2, i % 2 == 0 ? List.of(open) : List.of(open, later),
                    i % 3 == 0 ? Map.of(open, List.of(0, 1)) : Map.of()));
        }
        long one = statements(bookings.subList(0, 1)), six = statements(bookings);
        assertEquals(one, six, "the number of queries must not grow with the number of bookings");
        assertTrue(six <= 6, "summaries are loaded in a few batch queries, got " + six);
    }

    private long statements(List<Booking> bookings) {
        entityManager.flush();
        entityManager.clear();
        List<Long> ids = bookings.stream().map(Booking::getId).toList();
        List<Booking> fresh = entityManager.createQuery("select b from Booking b where b.id in :ids", Booking.class)
                .setParameter("ids", ids).getResultList();
        Statistics statistics = entityManagerFactory.unwrap(SessionFactory.class).getStatistics();
        statistics.setStatisticsEnabled(true);
        statistics.clear();
        Map<Long, List<com.flightplatform.backend.dto.CheckinDtos.DirectionSummary>> result = summaryService.summaries(fresh);
        long count = statistics.getPrepareStatementCount();
        statistics.setStatisticsEnabled(false);
        assertEquals(ids.size(), result.size());
        result.values().forEach(directions -> assertFalse(directions.isEmpty()));
        return count;
    }
}
