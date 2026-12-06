package com.flightplatform.backend.entity;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

/** V14: one line of a check-in order: a seat on a segment or an add-on for the direction. */
@Entity @Table(name = "checkin_order_items") @Getter @Setter @NoArgsConstructor
public class CheckinOrderItem {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) private Long id;
    @ManyToOne(fetch = FetchType.LAZY, optional = false) @JoinColumn(name = "order_id", nullable = false) private CheckinOrder order;
    @ManyToOne(fetch = FetchType.LAZY, optional = false) @JoinColumn(name = "passenger_id", nullable = false) private Passenger passenger;
    @Enumerated(EnumType.STRING) @Column(nullable = false) private CheckinItemKind kind;
    @ManyToOne(fetch = FetchType.LAZY) @JoinColumn(name = "flight_segment_id") private FlightSegment flightSegment;
    @ManyToOne(fetch = FetchType.LAZY) @JoinColumn(name = "aircraft_seat_id") private AircraftSeat aircraftSeat;
    @ManyToOne(fetch = FetchType.LAZY) @JoinColumn(name = "addon_id") private Addon addon;
    @Column(nullable = false) private Integer quantity = 1;
    @Column(name = "unit_price", nullable = false, precision = 10, scale = 2) private BigDecimal unitPrice;
    @Column(nullable = false, precision = 10, scale = 2) private BigDecimal amount;
}
