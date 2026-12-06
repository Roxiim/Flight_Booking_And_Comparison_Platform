package com.flightplatform.backend.entity;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

/** V14: cart of paid extras (seats and add-ons) of a check-in; prices are server snapshots. */
@Entity @Table(name = "checkin_orders") @Getter @Setter @NoArgsConstructor
public class CheckinOrder {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) private Long id;
    @ManyToOne(fetch = FetchType.LAZY, optional = false) @JoinColumn(name = "checkin_id", nullable = false) private Checkin checkin;
    @Enumerated(EnumType.STRING) @Column(nullable = false) private CheckinOrderStatus status;
    @Column(name = "total_amount", nullable = false, precision = 10, scale = 2) private BigDecimal totalAmount = BigDecimal.ZERO;
    @Column(nullable = false, length = 3) private String currency = "EUR";
    @Column(name = "holds_expire_at") private LocalDateTime holdsExpireAt;
    @Column(name = "idempotency_key", unique = true, length = 64) private String idempotencyKey;
    @Column(name = "created_at", nullable = false) private LocalDateTime createdAt;
    @Column(name = "paid_at") private LocalDateTime paidAt;
}
