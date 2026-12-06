package com.flightplatform.backend.controller;

import com.flightplatform.backend.dto.CheckinDtos;
import com.flightplatform.backend.security.AuthorizationService;
import com.flightplatform.backend.service.checkin.BoardingPassService;
import com.flightplatform.backend.service.checkin.CheckinCompletionService;
import com.flightplatform.backend.service.checkin.CheckinOrderService;
import com.flightplatform.backend.service.checkin.CheckinService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/** Online check-in (docs/features/checkin-design.md §7). Writes: the booking holder only (D9). */
@RestController
@RequestMapping("/api/v1")
@RequiredArgsConstructor
public class CheckinController {
    private final CheckinService checkins;
    private final CheckinOrderService orders;
    private final CheckinCompletionService completion;
    private final BoardingPassService boardingPasses;
    private final AuthorizationService authorization;

    @GetMapping("/bookings/{id}/checkin")
    public List<CheckinDtos.DirectionStatus> overview(@PathVariable Long id) {
        authorization.requireBookingAccess(id);
        return checkins.overview(id);
    }

    @PostMapping("/bookings/{id}/checkins")
    public ResponseEntity<CheckinDtos.Session> start(@PathVariable Long id, @Valid @RequestBody CheckinDtos.StartRequest request) {
        authorization.requireBookingWriteAccess(id);
        var started = checkins.start(id, request.bookingFlightId(), authorization.currentUserId());
        var body = checkins.session(started.checkin().getId());
        return started.created() ? ResponseEntity.created(ControllerUris.location(body.id())).body(body) : ResponseEntity.ok(body);
    }

    @GetMapping("/checkins/{id}")
    public CheckinDtos.Session session(@PathVariable Long id) {
        authorization.requireCheckinWriteAccess(id);
        return checkins.session(id);
    }

    @DeleteMapping("/checkins/{id}")
    public ResponseEntity<Void> abandon(@PathVariable Long id) {
        authorization.requireCheckinWriteAccess(id);
        checkins.abandon(id);
        return ResponseEntity.noContent().build();
    }

    @PutMapping("/checkins/{id}/passengers/{passengerId}")
    public CheckinDtos.PassengerView confirm(@PathVariable Long id, @PathVariable Long passengerId,
                                             @Valid @RequestBody CheckinDtos.PassengerRequest request) {
        authorization.requireCheckinWriteAccess(id);
        return checkins.confirmPassenger(id, passengerId, request);
    }

    @GetMapping("/checkins/{id}/segments/{segmentId}/seats")
    public CheckinDtos.SeatMap seats(@PathVariable Long id, @PathVariable Long segmentId) {
        authorization.requireCheckinWriteAccess(id);
        return checkins.seatMap(id, segmentId);
    }

    @PutMapping("/checkins/{id}/cart")
    public CheckinDtos.Cart cart(@PathVariable Long id, @Valid @RequestBody CheckinDtos.CartRequest request) {
        authorization.requireCheckinWriteAccess(id);
        return orders.replaceCart(id, request);
    }

    @DeleteMapping("/checkins/{id}/cart")
    public ResponseEntity<Void> clearCart(@PathVariable Long id) {
        authorization.requireCheckinWriteAccess(id);
        orders.clearCart(id);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/checkins/{id}/payment")
    public CheckinDtos.PaymentResult pay(@PathVariable Long id, @Valid @RequestBody CheckinDtos.PaymentRequest request) {
        authorization.requireCheckinWriteAccess(id);
        return orders.pay(id, request);
    }

    @PostMapping("/checkins/{id}/complete")
    public CheckinDtos.Completed complete(@PathVariable Long id, @RequestBody CheckinDtos.CompleteRequest request) {
        authorization.requireCheckinWriteAccess(id);
        return completion.complete(id, request);
    }

    /** The customer gets the passes with their QR codes; the platform admin only reads them, without QR (§19, 4.6). */
    @GetMapping("/checkins/{id}/boarding-passes")
    public List<?> boardingPasses(@PathVariable Long id) {
        authorization.requireCheckinReadAccess(id);
        return authorization.isPlatformAdmin() ? boardingPasses.forCheckinWithoutQr(id) : boardingPasses.forCheckin(id);
    }

}
