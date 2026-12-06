package com.flightplatform.backend.entity;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

/** V14: the online check-in session of one booking direction (one row per booking_flights row). */
@Entity @Table(name = "checkins") @Getter @Setter @NoArgsConstructor
public class Checkin {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) private Long id;
    @ManyToOne(fetch = FetchType.LAZY, optional = false) @JoinColumn(name = "booking_id", nullable = false) private Booking booking;
    @OneToOne(fetch = FetchType.LAZY, optional = false) @JoinColumn(name = "booking_flight_id", nullable = false, unique = true) private BookingFlight bookingFlight;
    @Enumerated(EnumType.STRING) @Column(nullable = false) private CheckinStatus status;
    @ManyToOne(fetch = FetchType.LAZY, optional = false) @JoinColumn(name = "started_by_user_id", nullable = false) private User startedBy;
    @Column(name = "started_at", nullable = false) private LocalDateTime startedAt;
    @Column(name = "expires_at", nullable = false) private LocalDateTime expiresAt;
    @Column(name = "completed_at") private LocalDateTime completedAt;
    @Column(name = "dangerous_goods_declared_at") private LocalDateTime dangerousGoodsDeclaredAt;
    @Column(name = "terms_accepted_at") private LocalDateTime termsAcceptedAt;
    @Column(name = "no_refund_acknowledged_at") private LocalDateTime noRefundAcknowledgedAt;
    @Version @Column(nullable = false) private Long version = 0L;
}
