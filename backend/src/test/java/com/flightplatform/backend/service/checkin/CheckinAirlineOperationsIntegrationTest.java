package com.flightplatform.backend.service.checkin;

import com.fasterxml.jackson.databind.JsonNode;
import com.flightplatform.backend.entity.*;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Check-in phase 4: the airline manifest shows the check-in (checked in, group, sequence, seat), the airline sets the
 * gate of its own segments, and the platform admin only reads the check-in state and boarding passes.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class CheckinAirlineOperationsIntegrationTest extends CheckinTestSupport {

    private String airlineAdmin(Airline airline) throws Exception {
        User admin = new User(); admin.setFirstName("Airline"); admin.setLastName("Admin");
        admin.setEmail("ci-ops-" + UUID.randomUUID() + "@example.com");
        admin.setPassword(PASSWORD); admin.setRole(UserRole.AIRLINE_ADMIN); admin.setAirline(airline);
        return login(userService.create(admin));
    }

    private long checkInEveryone(String token, Booking booking, Trip trip, boolean withDocument) throws Exception {
        long id = start(token, booking, trip);
        confirmAll(token, id, booking, withDocument);
        call(post("/api/v1/checkins/{id}/complete", id), token, declarations()).andExpect(status().isOk());
        return id;
    }

    private JsonNode manifest(String adminToken, Trip trip, String checkedIn) throws Exception {
        var request = get("/api/v1/airline-admin/manifest").param("flightId", String.valueOf(trip.flight().getId()));
        if (checkedIn != null) request.param("checkedIn", checkedIn);
        return read(call(request, adminToken, null).andExpect(status().isOk())).get("passengers");
    }

    @Test
    void theManifestShowsTheCheckInGroupSequenceAndSeatAndCanBeFilteredByCheckedIn() throws Exception {
        Trip trip = trip(airport("RO"), airport("RO"), 20, 6);
        User customer = user(UserRole.CUSTOMER);
        String token = login(customer);
        Booking booking = confirmedBooking(customer, 2, trip);
        String admin = airlineAdmin(trip.flight().getAirline());

        JsonNode before = manifest(admin, trip, null);
        assertThat(before.get("totalElements").asInt()).isEqualTo(2);
        for (JsonNode row : before.get("content")) {
            assertThat(row.get("checkedIn").asBoolean()).isFalse();
            assertThat(row.get("seatNumber").isNull()).as("a passenger without a seat is listed, unassigned").isTrue();
            assertThat(row.get("boardingGroup").isNull()).isTrue();
            assertThat(row.get("boardingSequence").isNull()).isTrue();
        }
        assertThat(manifest(admin, trip, "true").get("totalElements").asInt()).isZero();
        assertThat(manifest(admin, trip, "false").get("totalElements").asInt()).isEqualTo(2);

        checkInEveryone(token, booking, trip, false);

        JsonNode after = manifest(admin, trip, null);
        List<Integer> sequences = new ArrayList<>();
        for (JsonNode row : after.get("content")) {
            assertThat(row.get("checkedIn").asBoolean()).isTrue();
            assertThat(row.get("seatNumber").asText()).as("the seat given at check-in").isNotBlank();
            assertThat(row.get("boardingGroup").asInt()).isEqualTo(2);
            sequences.add(row.get("boardingSequence").asInt());
        }
        assertThat(sequences).containsExactlyInAnyOrder(1, 2);
        assertThat(manifest(admin, trip, "true").get("totalElements").asInt()).isEqualTo(2);
        assertThat(manifest(admin, trip, "false").get("totalElements").asInt()).isZero();
    }

    @Test
    void theManifestOnlyListsPassengersOfTheAirlinesOwnSegments() throws Exception {
        Trip own = trip(airport("RO"), airport("RO"), 20, 6);
        Trip other = trip(airport("RO"), airport("RO"), 20, 6);
        User customer = user(UserRole.CUSTOMER);
        String token = login(customer);
        confirmedBooking(customer, 1, own);
        Booking foreign = confirmedBooking(customer, 1, other);
        checkInEveryone(token, foreign, other, false);
        String admin = airlineAdmin(own.flight().getAirline());

        JsonNode all = read(call(get("/api/v1/airline-admin/manifest").param("checkedIn", "true"), admin, null)
                .andExpect(status().isOk())).get("passengers");
        assertThat(all.get("totalElements").asInt()).as("the other airline's checked-in passenger is not listed").isZero();
        JsonNode open = read(call(get("/api/v1/airline-admin/manifest"), admin, null).andExpect(status().isOk())).get("passengers");
        for (JsonNode row : open.get("content")) assertThat(row.get("flightId").asLong()).isEqualTo(own.flight().getId());
        call(get("/api/v1/airline-admin/manifest").param("flightId", String.valueOf(other.flight().getId())), admin, null)
                .andExpect(result -> assertThat(result.getResponse().getStatus()).isIn(403, 404));
    }

    @Test
    void theCsvHasTheCheckInColumnsAndNoDocumentData() throws Exception {
        Trip trip = trip(airport("RO"), airport("FR"), 20, 6);
        User customer = user(UserRole.CUSTOMER);
        String token = login(customer);
        Booking booking = confirmedBooking(customer, 2, trip);
        checkInEveryone(token, booking, trip, true);
        confirmedBooking(customer, 1, trip);
        String admin = airlineAdmin(trip.flight().getAirline());

        String csv = call(get("/api/v1/airline-admin/manifest/export").param("flightId", String.valueOf(trip.flight().getId())), admin, null)
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        String[] lines = csv.split("\r\n");
        assertThat(lines[0]).contains("Checked in,Group,Seq.,Seat");
        assertThat(lines).hasSize(4);
        assertThat(csv).contains("\"Yes\"").contains("\"No\"").contains("Unassigned");
        assertThat(csv).as("no travel document data").doesNotContain("X1234567").doesNotContain("AB1234567")
                .doesNotContain("PASSPORT").doesNotContainIgnoringCase("document");
    }

    @Test
    void theAirlineSetsTheGateOfItsOwnSegmentsAndTheBoardingPassShowsIt() throws Exception {
        Trip trip = trip(airport("RO"), airport("RO"), 20, 6);
        Trip other = trip(airport("RO"), airport("RO"), 20, 6);
        User customer = user(UserRole.CUSTOMER);
        String token = login(customer);
        Booking booking = confirmedBooking(customer, 1, trip);
        long checkin = checkInEveryone(token, booking, trip, false);
        String admin = airlineAdmin(trip.flight().getAirline());
        long flightId = trip.flight().getId();
        long segmentId = trip.segment(0).getId();

        call(put("/api/v1/airline-admin/flights/{f}/segments/{s}/gate", flightId, segmentId), admin, Map.of("gate", "B12"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.segmentId").value(segmentId)).andExpect(jsonPath("$.gate").value("B12"));
        call(get("/api/v1/checkins/{id}/boarding-passes", checkin), token, null)
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].gate").value("B12"));
        call(get("/api/v1/airline-admin/flights/options"), admin, null).andExpect(status().isOk())
                .andExpect(result -> assertThat(result.getResponse().getContentAsString()).contains("\"gate\":\"B12\""));

        for (String invalid : List.of("b12", "B-12", "ABCDEFGHI", "B 12")) {
            call(put("/api/v1/airline-admin/flights/{f}/segments/{s}/gate", flightId, segmentId), admin, Map.of("gate", invalid))
                    .andExpect(status().isUnprocessableEntity());
        }
        call(put("/api/v1/airline-admin/flights/{f}/segments/{s}/gate", other.flight().getId(), other.segment(0).getId()), admin, Map.of("gate", "C1"))
                .andExpect(result -> assertThat(result.getResponse().getStatus()).isIn(403, 404));
        call(put("/api/v1/airline-admin/flights/{f}/segments/{s}/gate", other.flight().getId(), segmentId), admin, Map.of("gate", "C1"))
                .andExpect(result -> assertThat(result.getResponse().getStatus()).isIn(403, 404));

        Map<String, Object> clear = new HashMap<>(); clear.put("gate", null);
        call(put("/api/v1/airline-admin/flights/{f}/segments/{s}/gate", flightId, segmentId), admin, clear)
                .andExpect(status().isOk()).andExpect(jsonPath("$.gate").doesNotExist());
        call(get("/api/v1/checkins/{id}/boarding-passes", checkin), token, null)
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].gate").value(BoardingPassService.gate(trip.segment(0))));
    }

    @Test
    void thePlatformAdminReadsTheCheckInAndBoardingPassesWithoutDocumentsAndCannotChangeAnything() throws Exception {
        Trip trip = trip(airport("RO"), airport("FR"), 20, 6);
        User customer = user(UserRole.CUSTOMER);
        String token = login(customer);
        Booking booking = confirmedBooking(customer, 1, trip);
        long checkin = checkInEveryone(token, booking, trip, true);
        User platform = user(UserRole.PLATFORM_ADMIN);
        String platformToken = login(platform);

        String overview = call(get("/api/v1/bookings/{id}/checkin", booking.getId()), platformToken, null)
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].status").value("COMPLETED"))
                .andExpect(jsonPath("$[0].checkinId").value(checkin)).andReturn().getResponse().getContentAsString();
        String passes = call(get("/api/v1/checkins/{id}/boarding-passes", checkin), platformToken, null)
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(1)).andReturn().getResponse().getContentAsString();
        assertThat(overview + passes).doesNotContain("X1234567").doesNotContain("PASSPORT").doesNotContain("expiryDate");
        // §19 (4.6): no QR code and no validation token for the platform admin, the field is not in the response at all
        JsonNode adminPass = json.readTree(passes).get(0);
        assertThat(adminPass.has("qrPngDataUri")).as("platform admin response has no QR field").isFalse();
        assertThat(adminPass.has("token")).isFalse();
        assertThat(adminPass.get("seat").asText()).isNotBlank();
        assertThat(adminPass.get("gate").asText()).isNotBlank();
        assertThat(passes).doesNotContain("data:image").doesNotContain("\"bp\"");
        // the customer keeps the QR code
        call(get("/api/v1/checkins/{id}/boarding-passes", checkin), token, null)
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].qrPngDataUri").value(org.hamcrest.Matchers.startsWith("data:image/png;base64,")));

        call(get("/api/v1/checkins/{id}", checkin), platformToken, null).andExpect(status().isForbidden());
        call(post("/api/v1/bookings/{id}/checkins", booking.getId()), platformToken,
                Map.of("bookingFlightId", direction(booking, trip).getId())).andExpect(status().isForbidden());
        call(post("/api/v1/checkins/{id}/complete", checkin), platformToken, declarations()).andExpect(status().isForbidden());
        call(put("/api/v1/airline-admin/flights/{f}/segments/{s}/gate", trip.flight().getId(), trip.segment(0).getId()), platformToken,
                Map.of("gate", "A1")).andExpect(status().isForbidden());
    }
}
