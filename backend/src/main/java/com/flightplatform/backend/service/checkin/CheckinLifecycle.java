package com.flightplatform.backend.service.checkin;

import com.flightplatform.backend.entity.*;
import com.flightplatform.backend.repository.*;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDateTime;

/**
 * How check-in follows the booking lifecycle (§4.7, §6, §8): a completed check-in blocks the customer's refund
 * (CHECKED_IN), a customer cancellation abandons an unfinished session, the D7 exception voids everything and the
 * cleanup job ends expired holds, carts and sessions. Called by BookingService and BookingExpirationJob.
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class CheckinLifecycle {
    private final CheckinRepository checkinRepository;
    private final CheckinOrderRepository orderRepository;
    private final BoardingPassRepository boardingPassRepository;
    private final BookingSeatRepository bookingSeatRepository;
    private final CheckinOrderService orderService;
    private final Clock clock;

    /** §6: any completed check-in on the booking blocks the customer cancellation with refund. */
    public boolean isCheckedIn(Long bookingId) {
        return checkinRepository.existsByBooking_IdAndStatus(bookingId, CheckinStatus.COMPLETED);
    }

    /** The customer cancelled (allowed only without a completed check-in): open sessions end and their carts are dropped. */
    @Transactional
    public void onBookingCancelled(Long bookingId) {
        for (Checkin checkin : checkinRepository.findByBooking_Id(bookingId)) {
            if (checkin.getStatus() != CheckinStatus.IN_PROGRESS) continue;
            orderService.discardDraft(checkin);
            checkin.setStatus(CheckinStatus.ABANDONED);
        }
    }

    /**
     * D7 after check-in: sessions become VOID, paid orders REFUNDED (their payments are refunded with the booking's),
     * carts are dropped and boarding passes become VOID. Their seat number stays as history; the link to the seat is
     * cleared because the caller releases the seats next.
     */
    @Transactional
    public void onFlightCancelled(Long bookingId) {
        for (Checkin checkin : checkinRepository.findByBooking_Id(bookingId)) {
            if (checkin.getStatus() != CheckinStatus.VOID) checkin.setStatus(CheckinStatus.VOID);
        }
        for (CheckinOrder order : orderRepository.findByCheckin_Booking_Id(bookingId)) {
            if (order.getStatus() == CheckinOrderStatus.PAID) order.setStatus(CheckinOrderStatus.REFUNDED);
            else if (order.getStatus() == CheckinOrderStatus.DRAFT) order.setStatus(CheckinOrderStatus.DISCARDED);
        }
        for (BoardingPass pass : boardingPassRepository.findByCheckin_Booking_Id(bookingId)) {
            pass.setStatus(BoardingPassStatus.VOID);
            pass.setBookingSeat(null);
        }
        boardingPassRepository.flush();
    }

    /** §8 cleanup: expired seat holds are deleted, expired carts discarded and inactive sessions abandoned. */
    @Transactional
    public int cleanupExpired() {
        LocalDateTime now = LocalDateTime.now(clock);
        int changes = bookingSeatRepository.deleteAllExpiredHolds(now);
        for (Long orderId : orderRepository.findExpiredDraftIds(now)) {
            CheckinOrder order = orderRepository.findById(orderId).orElse(null);
            if (order == null || order.getStatus() != CheckinOrderStatus.DRAFT) continue;
            orderService.discardDraft(order.getCheckin());
            changes++;
        }
        for (Long checkinId : checkinRepository.findExpiredInProgressIds(now)) {
            Checkin checkin = checkinRepository.findByIdForUpdate(checkinId).orElse(null);
            if (checkin == null || checkin.getStatus() != CheckinStatus.IN_PROGRESS || checkin.getExpiresAt().isAfter(now)) continue;
            orderService.discardDraft(checkin);
            checkin.setStatus(CheckinStatus.ABANDONED);
            changes++;
        }
        return changes;
    }
}
