package com.flightplatform.backend.entity;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import java.math.BigDecimal;

@Entity @Table(name = "booking_seats", uniqueConstraints = {
        @UniqueConstraint(name = "uk_booking_segment_seat", columnNames = {"flight_segment_id", "aircraft_seat_id"}),
        @UniqueConstraint(name = "uk_booking_segment_passenger", columnNames = {"booking_flight_id", "flight_segment_id", "passenger_id"})})
@Getter @Setter @NoArgsConstructor
public class BookingSeat {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) private Long id;
    @ManyToOne(fetch = FetchType.LAZY, optional = false) @JoinColumn(name = "booking_flight_id", nullable = false) private BookingFlight bookingFlight;
    @ManyToOne(fetch = FetchType.LAZY, optional = false) @JoinColumn(name = "flight_id", nullable = false) private Flight flight;
    @ManyToOne(fetch = FetchType.LAZY) @JoinColumn(name = "flight_segment_id") private FlightSegment flightSegment;
    @ManyToOne(fetch = FetchType.LAZY, optional = false) @JoinColumn(name = "passenger_id", nullable = false) private Passenger passenger;
    @ManyToOne(fetch = FetchType.LAZY, optional = false) @JoinColumn(name = "aircraft_seat_id", nullable = false) private AircraftSeat aircraftSeat;
    @Column(name = "seat_price", precision = 10, scale = 2) private BigDecimal seatPrice;
    /** V14: HELD while in a check-in cart (until heldUntil), ASSIGNED otherwise. */
    @Enumerated(EnumType.STRING) @Column(nullable = false) private BookingSeatStatus status = BookingSeatStatus.ASSIGNED;
    @Column(name = "held_until") private java.time.LocalDateTime heldUntil;
    @Enumerated(EnumType.STRING) @Column(nullable = false) private BookingSeatSource source = BookingSeatSource.BOOKING;
    @ManyToOne(fetch = FetchType.LAZY) @JoinColumn(name = "checkin_order_item_id") private CheckinOrderItem checkinOrderItem;
}
