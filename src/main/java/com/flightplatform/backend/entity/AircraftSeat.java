package com.flightplatform.backend.entity;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Entity
@Table(name = "aircraft_seats", uniqueConstraints = @UniqueConstraint(name = "uk_aircraft_seat_number", columnNames = {"aircraft_id", "seat_number"}))
@Getter @Setter @NoArgsConstructor
public class AircraftSeat {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "aircraft_id", nullable = false)
    private Aircraft aircraft;
    @Column(name = "seat_number", nullable = false, length = 10)
    private String seatNumber;
    @Enumerated(EnumType.STRING)
    @Column(name = "cabin_class", nullable = false)
    private CabinClass cabinClass;
    @Enumerated(EnumType.STRING)
    @Column(name = "seat_type")
    private SeatType seatType;
    @Column(name = "`row_number`", nullable = false)
    private int rowNumber;
    @Column(name = "seat_column", nullable = false, length = 3)
    private String seatColumn;
    @Enumerated(EnumType.STRING)
    @Column(name = "seat_category", nullable = false)
    private SeatCategory seatCategory = SeatCategory.STANDARD;
    @Column(name = "additional_price", nullable = false, precision = 10, scale = 2)
    private java.math.BigDecimal additionalPrice = java.math.BigDecimal.ZERO;

    @PrePersist
    @PreUpdate
    private void ensureLayoutCoordinates() {
        if (seatColumn != null && rowNumber > 0) return;
        if (seatNumber != null && seatNumber.matches("\\d{1,3}[A-Z]{1,3}")) {
            int split = 0;
            while (split < seatNumber.length() && Character.isDigit(seatNumber.charAt(split))) split++;
            if (rowNumber <= 0) rowNumber = Integer.parseInt(seatNumber.substring(0, split));
            if (seatColumn == null || seatColumn.isBlank()) seatColumn = seatNumber.substring(split);
        } else {
            if (rowNumber <= 0) rowNumber = 1;
            if (seatColumn == null || seatColumn.isBlank()) seatColumn = "A";
        }
        if (seatCategory == null) seatCategory = SeatCategory.STANDARD;
        if (additionalPrice == null) additionalPrice = java.math.BigDecimal.ZERO;
    }
}
