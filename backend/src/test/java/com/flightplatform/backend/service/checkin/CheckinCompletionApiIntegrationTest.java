package com.flightplatform.backend.service.checkin;

import com.fasterxml.jackson.databind.JsonNode;
import com.flightplatform.backend.dto.BookingDtos;
import com.flightplatform.backend.entity.*;
import com.flightplatform.backend.repository.BoardingPassRepository;
import com.flightplatform.backend.repository.CheckinRepository;
import com.flightplatform.backend.repository.FlightSegmentRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;

import static org.hamcrest.Matchers.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Check-in phase 2, §4.6: declarations, automatic free seats (D-CI-7), persisted boarding passes (D-CI-1, D-CI-8, D-CI-12). */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class CheckinCompletionApiIntegrationTest extends CheckinTestSupport {
    @Autowired BoardingPassRepository boardingPassRepository;
    @Autowired CheckinRepository checkinRepository;
    @Autowired FlightSegmentRepository flightSegmentRepository;
    @Autowired BoardingPassService boardingPassService;

    @Test
    void completingNeedsTheDeclarationsConfirmedPassengersAndNoUnpaidExtras() throws Exception {
        Trip trip = trip(airport("RO"), airport("RO"), 20, 6);
        User customer = user(UserRole.CUSTOMER);
        String token = login(customer);
        Booking booking = confirmedBooking(customer, 1, trip);
        long id = start(token, booking, trip);
        String url = "/api/v1/checkins/{id}/complete";

        call(post(url, id), token, Map.of("dangerousGoodsDeclared", true, "termsAccepted", true, "noRefundAcknowledged", false))
                .andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.message", startsWith("[DECLARATIONS_REQUIRED]")));
        call(post(url, id), token, declarations())
                .andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.message", startsWith("[PASSENGERS_NOT_CONFIRMED]")));
        confirmAll(token, id, booking, false);
        call(put("/api/v1/checkins/{id}/cart", id), token, Map.of("seats", List.of(Map.of("passengerId", passengersOf(booking).getFirst().getId(),
                "segmentId", trip.segment(0).getId(), "aircraftSeatId", seatId(trip, "1A"))), "addons", List.of()))
                .andExpect(status().isOk());
        call(post(url, id), token, declarations())
                .andExpect(status().isConflict()).andExpect(jsonPath("$.message", startsWith("[UNPAID_EXTRAS]")));
        // Emptying the cart is a conscious choice: the passenger then gets a free seat.
        call(delete("/api/v1/checkins/{id}/cart", id), token, null).andExpect(status().isNoContent());
        call(post(url, id), token, declarations()).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("COMPLETED"));
    }

    @Test
    void passengersWithoutASeatGetFreeAdjacentStandardSeatsAndEveryoneGetsABoardingPass() throws Exception {
        Trip trip = trip(airport("RO"), airport("RO"), 20, 6);
        User customer = user(UserRole.CUSTOMER);
        String token = login(customer);
        Booking booking = confirmedBooking(customer, 3, List.of(trip), Map.of(trip, List.of(0)));
        long id = start(token, booking, trip);
        confirmAll(token, id, booking, false);

        JsonNode done = read(call(post("/api/v1/checkins/{id}/complete", id), token, declarations()).andExpect(status().isOk()));
        assertEquals("COMPLETED", done.get("status").asText());
        JsonNode passes = done.get("boardingPasses");
        assertEquals(3, passes.size());
        List<String> seats = new ArrayList<>();
        passes.forEach(pass -> seats.add(pass.get("seat").asText()));
        assertEquals(List.of("3A", "3B", "3C"), seats, "standard seats, together, on one side of the aisle");
        assertEquals(1, passes.get(0).get("group").asInt(), "Priority Boarding boards first (D-CI-12)");
        assertEquals(2, passes.get(1).get("group").asInt());
        assertEquals(Set.of(1, 2, 3), Set.of(passes.get(0).get("sequence").asInt(), passes.get(1).get("sequence").asInt(), passes.get(2).get("sequence").asInt()));
        FlightSegment segment = trip.segment(0);
        assertEquals(segment.getDepartureTime().minusMinutes(40).toString(), passes.get(0).get("boardingTime").asText().substring(0, 16));
        assertEquals("G" + (segment.getId() % 30 + 1), passes.get(0).get("gate").asText(), "deterministic simulated gate (D-CI-8)");
        assertTrue(passes.get(0).get("qrPngDataUri").asText().startsWith("data:image/png;base64,"));
        assertEquals("VALID", passes.get(0).get("status").asText());

        List<BookingSeat> assigned = bookingSeatRepository.findByBookingFlight_Booking_Id(booking.getId());
        assertEquals(3, assigned.size());
        assertTrue(assigned.stream().allMatch(seat -> seat.getSource() == BookingSeatSource.CHECKIN_AUTO && seat.getSeatPrice().signum() == 0));
        assertEquals(CheckinStatus.COMPLETED, checkinRepository.findById(id).orElseThrow().getStatus());

        call(get("/api/v1/checkins/{id}/boarding-passes", id), token, null).andExpect(status().isOk()).andExpect(jsonPath("$", hasSize(3)));
        call(get("/api/v1/bookings/{id}/checkin", booking.getId()), token, null).andExpect(jsonPath("$[0].status").value("COMPLETED"));
        call(put("/api/v1/checkins/{id}/passengers/{pid}", id, passengersOf(booking).getFirst().getId()), token, Map.of("confirmed", true))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.message", startsWith("[ALREADY_CHECKED_IN]")));
        call(post("/api/v1/bookings/{id}/checkins", booking.getId()), token, Map.of("bookingFlightId", direction(booking, trip).getId()))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.message", startsWith("[ALREADY_CHECKED_IN]")));

        // The next check-in on the same segment continues the sequence; a gate set by the airline replaces the simulated one.
        segment.setGate("B12");
        flightSegmentRepository.save(segment);
        Booking second = confirmedBooking(customer, 1, trip);
        long secondId = start(token, second, trip);
        confirmAll(token, secondId, second, false);
        call(post("/api/v1/checkins/{id}/complete", secondId), token, declarations())
                .andExpect(jsonPath("$.boardingPasses[0].sequence").value(4))
                .andExpect(jsonPath("$.boardingPasses[0].gate").value("B12"));
    }

    @Test
    void aPaidSeatIsKeptAndWithoutStandardSeatsTheCheapestSpecialSeatIsGivenForFree() throws Exception {
        Trip trip = trip(airport("RO"), airport("RO"), 20, 3); // row 1 front (+12), row 2 legroom (+17), row 3 standard
        User customer = user(UserRole.CUSTOMER);
        String token = login(customer);
        // Another booking takes the whole standard row.
        List<BookingDtos.SeatSelection> row3 = new ArrayList<>();
        List<com.flightplatform.backend.dto.PassengerDtos.Request> six = new ArrayList<>();
        int index = 0;
        for (String column : List.of("A", "B", "C", "D", "E", "F")) {
            six.add(traveller("Row" + column));
            row3.add(new BookingDtos.SeatSelection(index++, seatId(trip, "3" + column)));
        }
        Booking full = bookingService.createBooking(customer.getId(), new BookingDtos.CreateRequest(six, List.of(new BookingDtos.ItinerarySelection(
                trip.flight().getId(), trip.fare().getId(), List.of(new BookingDtos.SegmentSelection(trip.segment(0).getId(), row3)), List.of()))));
        paymentService.processSimulatedPayment(paymentService.createPayment(full.getId(), PaymentMethod.CARD).getId(), true);

        Booking booking = confirmedBooking(customer, 2, trip);
        long id = start(token, booking, trip);
        confirmAll(token, id, booking, false);
        List<Passenger> passengers = passengersOf(booking);
        JsonNode cart = read(call(put("/api/v1/checkins/{id}/cart", id), token, Map.of("seats", List.of(Map.of("passengerId", passengers.get(0).getId(),
                "segmentId", trip.segment(0).getId(), "aircraftSeatId", seatId(trip, "2F"))), "addons", List.of())));
        call(post("/api/v1/checkins/{id}/payment", id), token, Map.of("orderId", cart.get("orderId").asLong(), "paymentMethod", "PAYPAL",
                "successful", true, "idempotencyKey", "upgrade-1")).andExpect(status().isOk());

        JsonNode done = read(call(post("/api/v1/checkins/{id}/complete", id), token, declarations()).andExpect(status().isOk()));
        Map<Long, String> seatByPassenger = new HashMap<>();
        done.get("boardingPasses").forEach(pass -> seatByPassenger.put(pass.get("passengerId").asLong(), pass.get("seat").asText()));
        assertEquals("2F", seatByPassenger.get(passengers.get(0).getId()), "the paid seat is kept");
        assertTrue(seatByPassenger.get(passengers.get(1).getId()).startsWith("1"), "free upgrade to the cheapest special seat (front row)");
        BookingSeat upgraded = bookingSeatRepository.findByBookingFlight_Booking_Id(booking.getId()).stream()
                .filter(seat -> seat.getPassenger().getId().equals(passengers.get(1).getId())).findFirst().orElseThrow();
        assertEquals(0, upgraded.getSeatPrice().signum());
        assertEquals(BookingSeatSource.CHECKIN_AUTO, upgraded.getSource());
    }

    @Test
    void aConnectionGetsOneBoardingPassPerPassengerAndSegmentAndThePlatformAdminCanReadThem() throws Exception {
        Trip trip = trip(airport("RO"), airport("DE"), 20, 6, airport("AT"));
        User customer = user(UserRole.CUSTOMER);
        String token = login(customer), admin = login(user(UserRole.PLATFORM_ADMIN)), stranger = login(user(UserRole.CUSTOMER));
        Booking booking = confirmedBooking(customer, 2, trip);
        long id = start(token, booking, trip);
        confirmAll(token, id, booking, true);
        JsonNode done = read(call(post("/api/v1/checkins/{id}/complete", id), token, declarations()).andExpect(status().isOk()));
        assertEquals(4, done.get("boardingPasses").size());

        call(get("/api/v1/checkins/{id}/boarding-passes", id), admin, null).andExpect(status().isOk()).andExpect(jsonPath("$", hasSize(4)));
        call(get("/api/v1/checkins/{id}/boarding-passes", id), stranger, null).andExpect(status().isForbidden());
        call(post("/api/v1/checkins/{id}/complete", id), admin, declarations()).andExpect(status().isForbidden());
    }

    @Test
    void theQrPayloadIsSignedAndCarriesNoDocumentOrBirthDate() throws Exception {
        Trip trip = trip(airport("RO"), airport("GB"), 20, 6);
        User customer = user(UserRole.CUSTOMER);
        String token = login(customer);
        Booking booking = confirmedBooking(customer, 1, trip);
        long id = start(token, booking, trip);
        confirmAll(token, id, booking, true);
        call(post("/api/v1/checkins/{id}/complete", id), token, declarations()).andExpect(status().isOk());

        BoardingPass pass = boardingPassRepository.findByCheckin_Booking_Id(booking.getId()).getFirst();
        String payload = boardingPassService.payload(pass);
        assertTrue(boardingPassService.verify(payload));
        assertFalse(boardingPassService.verify(payload.replace("\"group\":2", "\"group\":1")), "a changed payload no longer verifies");
        assertFalse(payload.contains("X1234567"));
        assertFalse(payload.contains(passengersOf(booking).getFirst().getDateOfBirth().toString()));
        assertTrue(payload.contains(booking.getBookingReference()));
    }
}
