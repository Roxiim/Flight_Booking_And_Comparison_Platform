package com.flightplatform.backend.service.checkin;

import com.fasterxml.jackson.databind.JsonNode;
import com.flightplatform.backend.entity.*;
import com.flightplatform.backend.repository.BoardingPassRepository;
import com.flightplatform.backend.repository.CheckinOrderRepository;
import com.flightplatform.backend.repository.CheckinRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;

import static org.hamcrest.Matchers.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Check-in phase 2, §6 and §4.7: no refund after check-in (CHECKED_IN) and the D7 exception when the airline cancels. */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class CheckinCancellationIntegrationTest extends CheckinTestSupport {
    @Autowired CheckinRepository checkinRepository;
    @Autowired CheckinOrderRepository orderRepository;
    @Autowired BoardingPassRepository boardingPassRepository;

    private record CheckedIn(Trip trip, Booking booking, String token, long checkinId) { }

    /** Early (priority) check-in 10 days ahead on a refundable fare: without check-in D8 would allow a refund. */
    private CheckedIn earlyCheckin(boolean complete) throws Exception {
        Trip trip = trip(airport("RO"), airport("RO"), 24 * 10, 6);
        User customer = user(UserRole.CUSTOMER);
        String token = login(customer);
        Booking booking = confirmedBooking(customer, 2, List.of(trip), Map.of(trip, List.of(0, 1)));
        call(get("/api/v1/bookings/{id}", booking.getId()), token, null).andExpect(jsonPath("$.booking.cancellable").value(true));
        long id = start(token, booking, trip);
        confirmAll(token, id, booking, false);
        if (complete) call(post("/api/v1/checkins/{id}/complete", id), token, declarations()).andExpect(status().isOk());
        return new CheckedIn(trip, booking, token, id);
    }

    @Test
    void afterCheckInTheBookingCanNoLongerBeCancelledWithARefund() throws Exception {
        CheckedIn c = earlyCheckin(true);
        call(get("/api/v1/bookings/{id}", c.booking().getId()), c.token(), null)
                .andExpect(jsonPath("$.booking.cancellable").value(false))
                .andExpect(jsonPath("$.booking.cancellationBlockedReason").value("CHECKED_IN"));
        call(get("/api/v1/bookings", c.booking().getId()), c.token(), null)
                .andExpect(jsonPath("$[0].cancellationBlockedReason").value("CHECKED_IN"));
        call(post("/api/v1/bookings/{id}/cancel", c.booking().getId()), c.token(), null)
                .andExpect(status().isConflict()).andExpect(jsonPath("$.message", startsWith("[CHECKED_IN]")));
        assertEquals(BookingStatus.CONFIRMED, bookingService.getById(c.booking().getId()).getStatus());
    }

    @Test
    void anUnfinishedCheckInDoesNotBlockCancellationAndIsAbandonedWithItsCart() throws Exception {
        CheckedIn c = earlyCheckin(false);
        Passenger first = passengersOf(c.booking()).getFirst();
        call(put("/api/v1/checkins/{id}/cart", c.checkinId()), c.token(), Map.of("seats", List.of(Map.of("passengerId", first.getId(),
                "segmentId", c.trip().segment(0).getId(), "aircraftSeatId", seatId(c.trip(), "1A"))), "addons", List.of())).andExpect(status().isOk());

        call(post("/api/v1/bookings/{id}/cancel", c.booking().getId()), c.token(), null).andExpect(status().isNoContent());
        assertEquals(CheckinStatus.ABANDONED, checkinRepository.findById(c.checkinId()).orElseThrow().getStatus());
        assertTrue(orderRepository.findByCheckin_Booking_Id(c.booking().getId()).stream().allMatch(o -> o.getStatus() == CheckinOrderStatus.DISCARDED));
        assertTrue(bookingSeatRepository.findByBookingFlight_Booking_Id(c.booking().getId()).isEmpty());
        assertTrue(paymentRepository.findByBooking_Id(c.booking().getId()).stream().allMatch(p -> p.getStatus() == PaymentStatus.REFUNDED));
    }

    @Test
    void whenTheAirlineCancelsTheFlightEverythingIsRefundedAndTheBoardingPassesBecomeVoid() throws Exception {
        CheckedIn c = earlyCheckin(false);
        Addon bag = baggageAddon();
        offer(c.trip(), bag, "30.00");
        Passenger first = passengersOf(c.booking()).getFirst();
        JsonNode cart = read(call(put("/api/v1/checkins/{id}/cart", c.checkinId()), c.token(), Map.of("seats", List.of(Map.of("passengerId", first.getId(),
                "segmentId", c.trip().segment(0).getId(), "aircraftSeatId", seatId(c.trip(), "1A"))),
                "addons", List.of(Map.of("passengerId", first.getId(), "addonId", bag.getId(), "quantity", 1)))));
        call(post("/api/v1/checkins/{id}/payment", c.checkinId()), c.token(), Map.of("orderId", cart.get("orderId").asLong(),
                "paymentMethod", "CARD", "successful", true, "idempotencyKey", "d7-1")).andExpect(status().isOk());
        call(post("/api/v1/checkins/{id}/complete", c.checkinId()), c.token(), declarations()).andExpect(status().isOk());

        flightService.cancel(c.trip().flight().getId());

        assertEquals(BookingStatus.CANCELLED, bookingService.getById(c.booking().getId()).getStatus());
        List<Payment> payments = paymentRepository.findByBooking_Id(c.booking().getId());
        assertEquals(2, payments.size());
        assertTrue(payments.stream().allMatch(p -> p.getStatus() == PaymentStatus.REFUNDED), "ticket and check-in payments are refunded");
        assertEquals(CheckinStatus.VOID, checkinRepository.findById(c.checkinId()).orElseThrow().getStatus());
        assertEquals(CheckinOrderStatus.REFUNDED, orderRepository.findById(cart.get("orderId").asLong()).orElseThrow().getStatus());
        List<BoardingPass> passes = boardingPassRepository.findByCheckin_Booking_Id(c.booking().getId());
        assertEquals(2, passes.size());
        assertTrue(passes.stream().allMatch(p -> p.getStatus() == BoardingPassStatus.VOID && p.getBookingSeat() == null && p.getSeatNumber() != null));
        assertTrue(bookingSeatRepository.findByBookingFlight_Booking_Id(c.booking().getId()).isEmpty(), "seats are released, as before");

        call(get("/api/v1/checkins/{id}/boarding-passes", c.checkinId()), c.token(), null)
                .andExpect(jsonPath("$[0].status").value("VOID"))
                .andExpect(jsonPath("$[0].qrPngDataUri").value(nullValue()));
        call(get("/api/v1/bookings/{id}/checkin", c.booking().getId()), c.token(), null).andExpect(jsonPath("$[0].status").value("VOID"));
    }

    @Test
    void anOpenSessionIsVoidedAndItsCartDiscardedWhenTheFlightIsCancelled() throws Exception {
        CheckedIn c = earlyCheckin(false);
        Passenger first = passengersOf(c.booking()).getFirst();
        call(put("/api/v1/checkins/{id}/cart", c.checkinId()), c.token(), Map.of("seats", List.of(Map.of("passengerId", first.getId(),
                "segmentId", c.trip().segment(0).getId(), "aircraftSeatId", seatId(c.trip(), "2B"))), "addons", List.of())).andExpect(status().isOk());
        flightService.cancel(c.trip().flight().getId());
        assertEquals(CheckinStatus.VOID, checkinRepository.findById(c.checkinId()).orElseThrow().getStatus());
        assertTrue(orderRepository.findByCheckin_Booking_Id(c.booking().getId()).stream().allMatch(o -> o.getStatus() == CheckinOrderStatus.DISCARDED));
    }
}
