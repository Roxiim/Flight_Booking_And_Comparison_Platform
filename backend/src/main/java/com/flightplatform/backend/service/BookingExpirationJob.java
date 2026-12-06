package com.flightplatform.backend.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** D6: periodically expires pending bookings whose 15-minute hold has passed (seats released, pending payments failed). */
@Slf4j
@Component
@RequiredArgsConstructor
public class BookingExpirationJob {
    private final BookingService bookingService;
    private final com.flightplatform.backend.service.checkin.CheckinLifecycle checkinLifecycle;

    @Scheduled(fixedDelayString = "${booking.expiration.check-interval-ms:60000}",
            initialDelayString = "${booking.expiration.initial-delay-ms:60000}")
    public void expireOverdueReservations() {
        int expired = bookingService.expireOverdueReservations();
        if (expired > 0) log.info("Expired {} overdue pending booking(s)", expired);
        // Check-in phase 2 (§8): expired seat holds, carts and inactive check-in sessions.
        int checkinChanges = checkinLifecycle.cleanupExpired();
        if (checkinChanges > 0) log.info("Cleaned up {} expired check-in hold(s), cart(s) or session(s)", checkinChanges);
    }
}
