package com.flightplatform.backend.service.checkin;

import com.fasterxml.jackson.databind.JsonNode;
import com.flightplatform.backend.entity.*;
import com.flightplatform.backend.repository.CheckinPassengerRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import static org.hamcrest.Matchers.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Check-in phase 2: window per direction, the session, passenger confirmation, documents (D-CI-5, D-CI-10, D-CI-11) and access. */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class CheckinSessionApiIntegrationTest extends CheckinTestSupport {
    @Autowired CheckinPassengerRepository checkinPassengerRepository;

    @Test
    void theOverviewShowsTheWindowOfEachDirectionAndPriorityOpensItEarlyOnlyForEveryone() throws Exception {
        Airport otp = airport("RO"), cdg = airport("FR");
        Trip soon = trip(otp, cdg, 20, 6), later = trip(cdg, otp, 24 * 10, 6);
        User customer = user(UserRole.CUSTOMER);
        String token = login(customer);

        Booking roundTrip = confirmedBooking(customer, 2, List.of(soon, later), Map.of(later, List.of(0)));
        call(get("/api/v1/bookings/{id}/checkin", roundTrip.getId()), token, null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(2)))
                .andExpect(jsonPath("$[0].direction").value("OUTBOUND"))
                .andExpect(jsonPath("$[0].status").value("OPEN"))
                .andExpect(jsonPath("$[0].opensAtLocal").isNotEmpty())
                .andExpect(jsonPath("$[0].closesAt").isNotEmpty())
                .andExpect(jsonPath("$[1].direction").value("RETURN"))
                .andExpect(jsonPath("$[1].status").value("NOT_OPEN"))
                .andExpect(jsonPath("$[1].blockedReason").value("NOT_OPEN_YET"))
                .andExpect(jsonPath("$[1].priorityWindow").value(false));

        Booking everyonePriority = confirmedBooking(customer, 2, List.of(later), Map.of(later, List.of(0, 1)));
        call(get("/api/v1/bookings/{id}/checkin", everyonePriority.getId()), token, null)
                .andExpect(jsonPath("$[0].status").value("OPEN"))
                .andExpect(jsonPath("$[0].priorityWindow").value(true));
    }

    @Test
    void startingTwiceReturnsTheSameSessionAndADomesticFlightNeedsNoDocument() throws Exception {
        Trip trip = trip(airport("RO"), airport("RO"), 20, 6);
        User customer = user(UserRole.CUSTOMER);
        String token = login(customer);
        Booking booking = confirmedBooking(customer, 2, trip);
        Map<String, Object> body = Map.of("bookingFlightId", direction(booking, trip).getId());

        JsonNode first = read(call(post("/api/v1/bookings/{id}/checkins", booking.getId()), token, body).andExpect(status().isCreated()));
        call(post("/api/v1/bookings/{id}/checkins", booking.getId()), token, body)
                .andExpect(status().isOk()).andExpect(jsonPath("$.id").value(first.get("id").asLong()));
        long id = first.get("id").asLong();

        call(get("/api/v1/checkins/{id}", id), token, null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("IN_PROGRESS"))
                .andExpect(jsonPath("$.documentRequired").value(false))
                .andExpect(jsonPath("$.passengers", hasSize(2)))
                .andExpect(jsonPath("$.passengers[0].confirmed").value(false))
                .andExpect(jsonPath("$.segments", hasSize(1)))
                .andExpect(jsonPath("$.segments[0].cabinClass").value("ECONOMY"))
                .andExpect(jsonPath("$.segments[0].seats[0].seatNumber").value(nullValue()));

        Passenger passenger = passengersOf(booking).getFirst();
        call(put("/api/v1/checkins/{id}/passengers/{pid}", id, passenger.getId()), token,
                Map.of("confirmed", true, "document", passport(LocalDate.now().plusYears(3))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.confirmed").value(true))
                .andExpect(jsonPath("$.document").value(nullValue()));
        CheckinPassenger stored = checkinPassengerRepository.findByCheckin_IdAndPassenger_Id(id, passenger.getId()).orElseThrow();
        assertNotNull(stored.getDetailsConfirmedAt());
        assertNull(stored.getDocumentNumber(), "nothing is stored for a domestic direction");
    }

    @Test
    void checkInCannotStartOutsideTheWindowOrBeforePayment() throws Exception {
        User customer = user(UserRole.CUSTOMER);
        String token = login(customer);
        Trip farAway = trip(airport("RO"), airport("RO"), 72, 6);
        Booking booking = confirmedBooking(customer, 1, farAway);
        call(post("/api/v1/bookings/{id}/checkins", booking.getId()), token, Map.of("bookingFlightId", direction(booking, farAway).getId()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message", startsWith("[CHECKIN_NOT_OPEN]")));

        Trip soon = trip(airport("RO"), airport("RO"), 20, 6);
        Booking pending = bookingService.createBooking(customer.getId(), new com.flightplatform.backend.dto.BookingDtos.CreateRequest(
                List.of(traveller("Pending")), List.of(new com.flightplatform.backend.dto.BookingDtos.ItinerarySelection(
                        soon.flight().getId(), soon.fare().getId(), List.of(), List.of()))));
        call(post("/api/v1/bookings/{id}/checkins", pending.getId()), token, Map.of("bookingFlightId", direction(pending, soon).getId()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message", startsWith("[BOOKING_NOT_CONFIRMED]")));
    }

    @Test
    void anInternationalDirectionNeedsAValidDocumentForEveryPassenger() throws Exception {
        Trip trip = trip(airport("RO"), airport("GB"), 20, 6);
        User customer = user(UserRole.CUSTOMER);
        String token = login(customer);
        Booking booking = confirmedBooking(customer, 1, trip);
        long id = start(token, booking, trip);
        Passenger passenger = passengersOf(booking).getFirst();
        String url = "/api/v1/checkins/{id}/passengers/{pid}";

        call(get("/api/v1/checkins/{id}", id), token, null)
                .andExpect(jsonPath("$.documentRequired").value(true))
                .andExpect(jsonPath("$.allowedDocumentTypes", contains("PASSPORT")))
                .andExpect(jsonPath("$.passengers[0].document.number").value("AB1234567"));
        call(put(url, id, passenger.getId()), token, Map.of("confirmed", true))
                .andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.message", startsWith("[DOCUMENT_REQUIRED]")));
        // Valid on the day of departure only: it must still be valid on the (local) arrival date.
        call(put(url, id, passenger.getId()), token, Map.of("confirmed", true, "document", passport(LocalDate.now().minusDays(1))))
                .andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.message", startsWith("[DOCUMENT_EXPIRED]")));
        call(put(url, id, passenger.getId()), token, Map.of("confirmed", true, "document",
                        Map.of("type", "PASSPORT", "number", "X1234567", "nationality", "XX", "issuingCountry", "RO", "expiryDate", "2040-01-01")))
                .andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.message", startsWith("[INVALID_COUNTRY]")));
        call(put(url, id, passenger.getId()), token, Map.of("confirmed", true, "document",
                        Map.of("type", "NATIONAL_ID", "number", "X1234567", "nationality", "RO", "issuingCountry", "RO", "expiryDate", "2040-01-01")))
                .andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.message", startsWith("[DOCUMENT_TYPE_NOT_ALLOWED]")));
        call(put(url, id, passenger.getId()), token, Map.of("confirmed", true, "document",
                        Map.of("type", "PASSPORT", "number", "x12 34 567", "nationality", "ro", "issuingCountry", "RO", "expiryDate", "2040-01-01")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.document.number").value("X1234567"))
                .andExpect(jsonPath("$.document.nationality").value("RO"));

        // The full number is only in the check-in session; booking details keep it masked (D-CI-9).
        call(get("/api/v1/bookings/{id}", booking.getId()), token, null)
                .andExpect(jsonPath("$.passengers[0].passportNumber").value("•••• 4567"));
    }

    @Test
    void aNationalIdIsAcceptedWhenEverySegmentStaysInsideTheEuEeaOrSwitzerland() throws Exception {
        Trip trip = trip(airport("RO"), airport("CH"), 20, 6, airport("DE"));
        User customer = user(UserRole.CUSTOMER);
        String token = login(customer);
        Booking booking = confirmedBooking(customer, 1, trip);
        long id = start(token, booking, trip);
        call(get("/api/v1/checkins/{id}", id), token, null)
                .andExpect(jsonPath("$.allowedDocumentTypes", contains("PASSPORT", "NATIONAL_ID")));
        call(put("/api/v1/checkins/{id}/passengers/{pid}", id, passengersOf(booking).getFirst().getId()), token, Map.of("confirmed", true,
                        "document", Map.of("type", "NATIONAL_ID", "number", "RX123456", "nationality", "RO", "issuingCountry", "RO", "expiryDate", "2040-01-01")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.document.type").value("NATIONAL_ID"));
    }

    @Test
    void oneInternationalLegMakesTheWholeDirectionNeedADocumentAndAMissingCountryCodeCountsAsInternational() throws Exception {
        Trip mixed = trip(airport("RO"), airport("DE"), 20, 6, airport("RO"));
        User customer = user(UserRole.CUSTOMER);
        String token = login(customer);
        Booking booking = confirmedBooking(customer, 1, mixed);
        long id = start(token, booking, mixed);
        call(get("/api/v1/checkins/{id}", id), token, null)
                .andExpect(jsonPath("$.documentRequired").value(true))
                .andExpect(jsonPath("$.internationalSegmentIds", contains(mixed.segment(1).getId().intValue())));

        Airport unknown = airport("RO");
        unknown.setCountryCode(null);
        airportRepository.save(unknown);
        Trip noCode = trip(airport("RO"), unknown, 20, 6);
        Booking other = confirmedBooking(customer, 1, noCode);
        call(get("/api/v1/checkins/{id}", start(token, other, noCode)), token, null)
                .andExpect(jsonPath("$.documentRequired").value(true));
    }

    @Test
    void onlyTheOwnerWritesAndThePlatformAdminOnlyReadsTheOverview() throws Exception {
        Trip trip = trip(airport("RO"), airport("RO"), 20, 6);
        User owner = user(UserRole.CUSTOMER);
        String ownerToken = login(owner), strangerToken = login(user(UserRole.CUSTOMER)), adminToken = login(user(UserRole.PLATFORM_ADMIN));
        Booking booking = confirmedBooking(owner, 1, trip);
        Map<String, Object> body = Map.of("bookingFlightId", direction(booking, trip).getId());

        call(post("/api/v1/bookings/{id}/checkins", booking.getId()), strangerToken, body).andExpect(status().isForbidden());
        call(post("/api/v1/bookings/{id}/checkins", booking.getId()), adminToken, body).andExpect(status().isForbidden());
        long id = start(ownerToken, booking, trip);
        call(get("/api/v1/checkins/{id}", id), strangerToken, null).andExpect(status().isForbidden());
        call(get("/api/v1/checkins/{id}", id), adminToken, null).andExpect(status().isForbidden());
        call(put("/api/v1/checkins/{id}/passengers/{pid}", id, passengersOf(booking).getFirst().getId()), adminToken, Map.of("confirmed", true))
                .andExpect(status().isForbidden());
        call(get("/api/v1/bookings/{id}/checkin", booking.getId()), adminToken, null)
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].status").value("IN_PROGRESS"));
        call(get("/api/v1/bookings/{id}/checkin", booking.getId()), strangerToken, null).andExpect(status().isForbidden());

        // A passenger of another booking is not part of this check-in.
        Booking another = confirmedBooking(owner, 1, trip);
        call(put("/api/v1/checkins/{id}/passengers/{pid}", id, passengersOf(another).getFirst().getId()), ownerToken, Map.of("confirmed", true))
                .andExpect(status().isNotFound());
        call(post("/api/v1/bookings/{id}/checkins", booking.getId()), ownerToken, Map.of("bookingFlightId", direction(another, trip).getId()))
                .andExpect(status().isNotFound());
    }

    @Test
    void anAbandonedSessionCanBeReopenedWithItsConfirmationsKept() throws Exception {
        Trip trip = trip(airport("RO"), airport("RO"), 20, 6);
        User customer = user(UserRole.CUSTOMER);
        String token = login(customer);
        Booking booking = confirmedBooking(customer, 1, trip);
        long id = start(token, booking, trip);
        confirmAll(token, id, booking, false);
        call(delete("/api/v1/checkins/{id}", id), token, null).andExpect(status().isNoContent());
        call(get("/api/v1/bookings/{id}/checkin", booking.getId()), token, null).andExpect(jsonPath("$[0].status").value("OPEN"));
        call(put("/api/v1/checkins/{id}/passengers/{pid}", id, passengersOf(booking).getFirst().getId()), token, Map.of("confirmed", true))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.message", startsWith("[SESSION_EXPIRED]")));

        assertEquals(id, start(token, booking, trip));
        call(get("/api/v1/checkins/{id}", id), token, null)
                .andExpect(jsonPath("$.status").value("IN_PROGRESS"))
                .andExpect(jsonPath("$.passengers[0].confirmed").value(true));
    }
}
