package com.flightplatform.backend.service.checkin;

import com.fasterxml.jackson.databind.JsonNode;
import com.flightplatform.backend.dto.BookingDtos;
import com.flightplatform.backend.entity.*;
import com.flightplatform.backend.repository.CheckinOrderRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import static org.hamcrest.Matchers.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Check-in phase 2, §4.4–§4.5: the cart (server prices, held seats, add-on limits) and the simulated payment. */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class CheckinCartAndPaymentApiIntegrationTest extends CheckinTestSupport {
    @Autowired CheckinOrderRepository orderRepository;

    private record Session(Trip trip, Booking booking, String token, long id, List<Passenger> passengers) {
        Passenger passenger(int index) { return passengers.get(index); }
    }

    private Session session(int passengers, boolean priorityAtBooking) throws Exception {
        Trip trip = trip(airport("RO"), airport("RO"), 20, 6);
        User customer = user(UserRole.CUSTOMER);
        String token = login(customer);
        Booking booking = confirmedBooking(customer, passengers, List.of(trip), priorityAtBooking ? Map.of(trip, List.of(0)) : Map.of());
        return new Session(trip, booking, token, start(token, booking, trip), passengersOf(booking));
    }

    private Map<String, Object> seat(Session s, int passenger, String seatNumber) {
        return Map.of("passengerId", s.passenger(passenger).getId(), "segmentId", s.trip().segment(0).getId(), "aircraftSeatId", seatId(s.trip(), seatNumber));
    }

    private Map<String, Object> addon(Session s, int passenger, Addon addon, int quantity) {
        return Map.of("passengerId", s.passenger(passenger).getId(), "addonId", addon.getId(), "quantity", quantity);
    }

    private JsonNode cart(Session s, List<?> seats, List<?> addons) throws Exception {
        return read(call(put("/api/v1/checkins/{id}/cart", s.id()), s.token(), Map.of("seats", seats, "addons", addons)).andExpect(status().isOk()));
    }

    private JsonNode seatOnMap(Session s, String seatNumber) throws Exception {
        JsonNode map = read(call(get("/api/v1/checkins/{id}/segments/{sid}/seats", s.id(), s.trip().segment(0).getId()), s.token(), null)
                .andExpect(status().isOk()));
        for (JsonNode seat : map.get("seats")) if (seat.get("seatNumber").asText().equals(seatNumber)) return seat;
        throw new AssertionError("no seat " + seatNumber);
    }

    @Test
    void theSeatMapShowsTheFullAndThePriorityPriceOfEverySeat() throws Exception {
        Session s = session(1, false);
        JsonNode standard = seatOnMap(s, "3A"), front = seatOnMap(s, "1A"), legroom = seatOnMap(s, "2A");
        assertEquals(new BigDecimal("8.00"), standard.get("price").decimalValue().setScale(2, java.math.RoundingMode.HALF_UP));
        assertEquals(BigDecimal.ZERO.setScale(2), standard.get("priorityPrice").decimalValue().setScale(2, java.math.RoundingMode.HALF_UP));
        assertEquals(new BigDecimal("20.00"), front.get("price").decimalValue().setScale(2, java.math.RoundingMode.HALF_UP));
        assertEquals(new BigDecimal("12.00"), front.get("priorityPrice").decimalValue().setScale(2, java.math.RoundingMode.HALF_UP));
        assertEquals(new BigDecimal("25.00"), legroom.get("price").decimalValue().setScale(2, java.math.RoundingMode.HALF_UP));
        assertTrue(standard.get("available").asBoolean());
    }

    @Test
    void theCartHoldsTheChosenSeatsAtServerPricesAndReplacingItReleasesThem() throws Exception {
        Session s = session(2, false);
        Addon bag = baggageAddon();
        offer(s.trip(), bag, "30.00");

        JsonNode cart = cart(s, List.of(seat(s, 0, "3A"), seat(s, 1, "1A")), List.of(addon(s, 1, bag, 2)));
        assertEquals("DRAFT", cart.get("status").asText());
        assertEquals(new BigDecimal("88.00"), cart.get("total").decimalValue().setScale(2, java.math.RoundingMode.HALF_UP)); // 8 + 20 + 2 × 30
        assertEquals(3, cart.get("lines").size());
        assertNotNull(cart.get("holdsExpireAt").asText());
        assertTrue(seatOnMap(s, "3A").get("heldByThisCheckin").asBoolean());
        call(get("/api/v1/checkins/{id}", s.id()), s.token(), null)
                .andExpect(jsonPath("$.segments[0].seats[0].status").value("HELD"))
                .andExpect(jsonPath("$.cart.orderId").value(cart.get("orderId").asLong()));

        // Somebody else sees the held seat as taken and cannot put it in their cart.
        Session rival = rivalOnSameFlight(s);
        assertFalse(seatOnMap(rival, "3A").get("available").asBoolean());
        call(put("/api/v1/checkins/{id}/cart", rival.id()), rival.token(), Map.of("seats", List.of(seat(rival, 0, "3A")), "addons", List.of()))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.message", startsWith("[SEAT_TAKEN]")));

        // Replacing the cart keeps the order and frees 3A.
        JsonNode replaced = cart(s, List.of(seat(s, 0, "4A")), List.of());
        assertEquals(cart.get("orderId").asLong(), replaced.get("orderId").asLong());
        assertEquals(new BigDecimal("8.00"), replaced.get("total").decimalValue().setScale(2, java.math.RoundingMode.HALF_UP));
        assertTrue(seatOnMap(rival, "3A").get("available").asBoolean());

        call(delete("/api/v1/checkins/{id}/cart", s.id()), s.token(), null).andExpect(status().isNoContent());
        assertTrue(seatOnMap(rival, "4A").get("available").asBoolean());
        call(get("/api/v1/checkins/{id}", s.id()), s.token(), null).andExpect(jsonPath("$.cart.orderId").value(nullValue()));
    }

    /** A second customer checking in on the same flight. */
    private Session rivalOnSameFlight(Session s) throws Exception {
        User rival = user(UserRole.CUSTOMER);
        String token = login(rival);
        Booking booking = confirmedBooking(rival, 1, s.trip());
        return new Session(s.trip(), booking, token, start(token, booking, s.trip()), passengersOf(booking));
    }

    @Test
    void priorityBoardingInTheCartMakesTheStandardSeatFreeAndLeavesOnlyTheSurchargeOnSpecialSeats() throws Exception {
        Session s = session(2, false);
        Addon priority = priorityAddon();
        JsonNode cart = cart(s, List.of(seat(s, 0, "3A"), seat(s, 1, "1B")), List.of(addon(s, 0, priority, 1), addon(s, 1, priority, 1)));
        // 2 × 15 priority + 0 (standard) + 12 (front-row surcharge only)
        assertEquals(new BigDecimal("42.00"), cart.get("total").decimalValue().setScale(2, java.math.RoundingMode.HALF_UP));
        assertTrue(lineAmounts(cart).containsAll(List.of(new BigDecimal("0.00"), new BigDecimal("12.00"), new BigDecimal("15.00"))));
    }

    @Test
    void priorityBoughtAtBookingAlreadyMakesTheStandardSeatFreeAndItCannotBeBoughtTwice() throws Exception {
        Session s = session(2, true);
        JsonNode cart = cart(s, List.of(seat(s, 0, "3A"), seat(s, 1, "3B")), List.of());
        assertEquals(new BigDecimal("8.00"), cart.get("total").decimalValue().setScale(2, java.math.RoundingMode.HALF_UP)); // only passenger 2 pays
        call(put("/api/v1/checkins/{id}/cart", s.id()), s.token(), Map.of("seats", List.of(), "addons", List.of(addon(s, 0, priorityAddon(), 1))))
                .andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.message", startsWith("[ADDON_LIMIT]")));
    }

    @Test
    void theCartRejectsSeatsAndAddOnsThatBreakTheRules() throws Exception {
        Session s = session(1, false);
        Trip elsewhere = trip(airport("RO"), airport("RO"), 20, 6);
        String url = "/api/v1/checkins/{id}/cart";
        call(put(url, s.id()), s.token(), Map.of("seats", List.of(Map.of("passengerId", s.passenger(0).getId(),
                        "segmentId", s.trip().segment(0).getId(), "aircraftSeatId", seatId(elsewhere, "3A"))), "addons", List.of()))
                .andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.message", startsWith("[SEAT_NOT_ON_SEGMENT]")));
        call(put(url, s.id()), s.token(), Map.of("seats", List.of(Map.of("passengerId", s.passenger(0).getId(),
                        "segmentId", elsewhere.segment(0).getId(), "aircraftSeatId", seatId(elsewhere, "3A"))), "addons", List.of()))
                .andExpect(status().isNotFound());
        Addon notOffered = baggageAddon();
        addonPriceRepository.findByFlight_IdAndAddon_Id(s.trip().flight().getId(), notOffered.getId()).ifPresent(addonPriceRepository::delete);
        call(put(url, s.id()), s.token(), Map.of("seats", List.of(), "addons", List.of(addon(s, 0, notOffered, 1))))
                .andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.message", startsWith("[ADDON_NOT_OFFERED]")));
        Addon bag = baggageAddon();
        offer(s.trip(), bag, "30.00");
        call(put(url, s.id()), s.token(), Map.of("seats", List.of(), "addons", List.of(addon(s, 0, bag, 4))))
                .andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.message", startsWith("[ADDON_LIMIT]")));
    }

    @Test
    void aSeatBoughtAtBookingCannotBeChangedAtCheckIn() throws Exception {
        Trip trip = trip(airport("RO"), airport("RO"), 20, 6);
        User customer = user(UserRole.CUSTOMER);
        String token = login(customer);
        Booking booking = bookingService.createBooking(customer.getId(), new BookingDtos.CreateRequest(List.of(traveller("Seated")),
                List.of(new BookingDtos.ItinerarySelection(trip.flight().getId(), trip.fare().getId(),
                        List.of(new BookingDtos.SegmentSelection(trip.segment(0).getId(), List.of(new BookingDtos.SeatSelection(0, seatId(trip, "5C"))))),
                        List.of()))));
        paymentService.processSimulatedPayment(paymentService.createPayment(booking.getId(), PaymentMethod.CARD).getId(), true);
        long id = start(token, booking, trip);
        call(put("/api/v1/checkins/{id}/cart", id), token, Map.of("seats", List.of(Map.of("passengerId", passengersOf(booking).getFirst().getId(),
                        "segmentId", trip.segment(0).getId(), "aircraftSeatId", seatId(trip, "6C"))), "addons", List.of()))
                .andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.message", startsWith("[SEAT_ALREADY_ASSIGNED]")));
    }

    @Test
    void aSuccessfulPaymentAssignsTheSeatsAndAddsTheAddOnsAndARepeatedRequestDoesNotPayTwice() throws Exception {
        Session s = session(1, false);
        Addon bag = baggageAddon();
        offer(s.trip(), bag, "30.00");
        BigDecimal bookingTotal = bookingService.getById(s.booking().getId()).getTotalPrice();
        JsonNode cart = cart(s, List.of(seat(s, 0, "2C")), List.of(addon(s, 0, bag, 1)));
        Map<String, Object> pay = Map.of("orderId", cart.get("orderId").asLong(), "paymentMethod", "CARD", "successful", true, "idempotencyKey", "key-1");

        JsonNode paid = read(call(post("/api/v1/checkins/{id}/payment", s.id()), s.token(), pay).andExpect(status().isOk()));
        assertEquals("PAID", paid.get("orderStatus").asText());
        assertEquals("COMPLETED", paid.get("paymentStatus").asText());
        assertEquals(new BigDecimal("55.00"), paid.get("amount").decimalValue().setScale(2, java.math.RoundingMode.HALF_UP)); // 8 + 17 + 30
        call(post("/api/v1/checkins/{id}/payment", s.id()), s.token(), pay)
                .andExpect(status().isOk()).andExpect(jsonPath("$.paymentId").value(paid.get("paymentId").asLong()));
        call(post("/api/v1/checkins/{id}/payment", s.id()), s.token(), Map.of("orderId", cart.get("orderId").asLong(),
                        "paymentMethod", "CARD", "successful", true, "idempotencyKey", "key-2"))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.message", startsWith("[ORDER_NOT_DRAFT]")));

        List<Payment> payments = paymentRepository.findByBooking_Id(s.booking().getId());
        assertEquals(2, payments.size(), "the ticket payment and one check-in payment");
        Payment checkinPayment = payments.stream().filter(p -> p.getCheckinOrder() != null).findFirst().orElseThrow();
        assertEquals(PaymentStatus.COMPLETED, checkinPayment.getStatus());
        BookingSeat assigned = bookingSeatRepository.findByBookingFlight_Booking_Id(s.booking().getId()).getFirst();
        assertEquals(BookingSeatStatus.ASSIGNED, assigned.getStatus());
        assertEquals(BookingSeatSource.CHECKIN_PAID, assigned.getSource());
        assertNull(assigned.getHeldUntil());
        BookingAddon boughtBag = bookingAddonRepository.findByBookingFlight_Booking_Id(s.booking().getId()).stream()
                .filter(line -> line.getAddon().getId().equals(bag.getId())).findFirst().orElseThrow();
        assertEquals(cart.get("orderId").asLong(), boughtBag.getCheckinOrder().getId());
        assertEquals(0, bookingTotal.compareTo(bookingService.getById(s.booking().getId()).getTotalPrice()), "the ticket total does not change");
        call(get("/api/v1/checkins/{id}", s.id()), s.token(), null)
                .andExpect(jsonPath("$.segments[0].seats[0].status").value("ASSIGNED"))
                .andExpect(jsonPath("$.cart.orderId").value(nullValue()));
    }

    @Test
    void aFailedPaymentAppliesNothingAndTheCartCanBeBuiltAgain() throws Exception {
        Session s = session(1, false);
        JsonNode cart = cart(s, List.of(seat(s, 0, "1A")), List.of(addon(s, 0, priorityAddon(), 1)));
        JsonNode failed = read(call(post("/api/v1/checkins/{id}/payment", s.id()), s.token(), Map.of("orderId", cart.get("orderId").asLong(),
                "paymentMethod", "CARD", "successful", false, "idempotencyKey", "fail-1")).andExpect(status().isOk()));
        assertEquals("FAILED", failed.get("orderStatus").asText());
        assertEquals("FAILED", failed.get("paymentStatus").asText());
        assertTrue(bookingSeatRepository.findByBookingFlight_Booking_Id(s.booking().getId()).isEmpty());
        assertTrue(bookingAddonRepository.findByBookingFlight_Booking_Id(s.booking().getId()).isEmpty());
        assertTrue(rivalSeesFree(s, "1A"));
        JsonNode again = cart(s, List.of(seat(s, 0, "1A")), List.of());
        assertNotEquals(cart.get("orderId").asLong(), again.get("orderId").asLong());
    }

    private boolean rivalSeesFree(Session s, String seatNumber) throws Exception {
        return seatOnMap(rivalOnSameFlight(s), seatNumber).get("available").asBoolean();
    }

    @Test
    void seatsHeldInAnUnpaidCartAreNotShownAsBookedSeats(@Autowired jakarta.persistence.EntityManager em) throws Exception {
        Session s = session(1, false);
        cart(s, List.of(seat(s, 0, "3A")), List.of());
        em.flush(); em.clear();
        call(get("/api/v1/bookings/{id}", s.booking().getId()), s.token(), null)
                .andExpect(status().isOk()).andExpect(jsonPath("$.flights[0].seats.length()").value(0));
    }

    @Test
    void aCartThatCostsNothingNeedsNoPayment() throws Exception {
        Session s = session(1, true);
        JsonNode cart = cart(s, List.of(seat(s, 0, "3A")), List.of());
        assertEquals(BigDecimal.ZERO.setScale(2), cart.get("total").decimalValue().setScale(2, java.math.RoundingMode.HALF_UP));
        JsonNode result = read(call(post("/api/v1/checkins/{id}/payment", s.id()), s.token(), Map.of("orderId", cart.get("orderId").asLong(),
                "paymentMethod", "CARD", "successful", true, "idempotencyKey", "free-1")).andExpect(status().isOk()));
        assertEquals("PAID", result.get("orderStatus").asText());
        assertTrue(result.get("paymentId").isNull());
        BookingSeat seat = bookingSeatRepository.findByBookingFlight_Booking_Id(s.booking().getId()).getFirst();
        assertEquals(BookingSeatSource.CHECKIN_PRIORITY, seat.getSource());
        assertEquals(1, paymentRepository.findByBooking_Id(s.booking().getId()).size(), "no payment row for 0 €");
    }

    @Test
    void anExpiredHoldCannotBePaidAndTheSeatIsFreeForOthers() throws Exception {
        Session s = session(1, false);
        JsonNode cart = cart(s, List.of(seat(s, 0, "4D")), List.of());
        CheckinOrder order = orderRepository.findById(cart.get("orderId").asLong()).orElseThrow();
        LocalDateTime past = LocalDateTime.now().minusMinutes(1);
        order.setHoldsExpireAt(past);
        bookingSeatRepository.findByBookingFlight_Booking_Id(s.booking().getId()).forEach(seat -> seat.setHeldUntil(past));
        bookingSeatRepository.flush();

        assertTrue(rivalSeesFree(s, "4D"));
        call(post("/api/v1/checkins/{id}/payment", s.id()), s.token(), Map.of("orderId", order.getId(),
                        "paymentMethod", "CARD", "successful", true, "idempotencyKey", "late-1"))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.message", startsWith("[HOLD_EXPIRED]")));
        assertEquals(1, paymentRepository.findByBooking_Id(s.booking().getId()).size());
    }

    private static List<BigDecimal> lineAmounts(JsonNode cart) {
        List<BigDecimal> amounts = new java.util.ArrayList<>();
        cart.get("lines").forEach(line -> amounts.add(line.get("amount").decimalValue().setScale(2, java.math.RoundingMode.HALF_UP)));
        return amounts;
    }
}
