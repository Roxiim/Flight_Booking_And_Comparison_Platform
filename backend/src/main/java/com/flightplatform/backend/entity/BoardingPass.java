package com.flightplatform.backend.entity;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * V14 (D-CI-1, D10 revised): the persisted boarding pass of one passenger on one segment. The seat number is a
 * snapshot, so the pass stays readable as history after D7 releases the seat (booking_seat_id becomes NULL).
 */
@Entity @Table(name = "boarding_passes", uniqueConstraints = {
        @UniqueConstraint(name = "uk_boarding_pass_passenger_segment", columnNames = {"passenger_id", "flight_segment_id"}),
        @UniqueConstraint(name = "uk_boarding_pass_segment_sequence", columnNames = {"flight_segment_id", "sequence_number"})})
@Getter @Setter @NoArgsConstructor
public class BoardingPass {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) private Long id;
    @ManyToOne(fetch = FetchType.LAZY, optional = false) @JoinColumn(name = "checkin_id", nullable = false) private Checkin checkin;
    @ManyToOne(fetch = FetchType.LAZY, optional = false) @JoinColumn(name = "passenger_id", nullable = false) private Passenger passenger;
    @ManyToOne(fetch = FetchType.LAZY, optional = false) @JoinColumn(name = "flight_segment_id", nullable = false) private FlightSegment flightSegment;
    @ManyToOne(fetch = FetchType.LAZY) @JoinColumn(name = "booking_seat_id") private BookingSeat bookingSeat;
    @Column(name = "seat_number", nullable = false, length = 10) private String seatNumber;
    @Column(name = "boarding_group", nullable = false) private Integer boardingGroup;
    @Column(name = "sequence_number", nullable = false) private Integer sequenceNumber;
    @Column(name = "boarding_time", nullable = false) private LocalDateTime boardingTime;
    @Enumerated(EnumType.STRING) @Column(nullable = false) private BoardingPassStatus status;
    @Column(nullable = false, unique = true, length = 32) private String token;
    @Column(name = "issued_at", nullable = false) private LocalDateTime issuedAt;
}
