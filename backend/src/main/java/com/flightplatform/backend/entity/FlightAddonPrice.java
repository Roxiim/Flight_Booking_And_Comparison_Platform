package com.flightplatform.backend.entity;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import java.math.BigDecimal;

@Entity
@Table(name = "flight_addon_prices", uniqueConstraints = @UniqueConstraint(
        name = "uk_flight_addon_price", columnNames = {"flight_id", "addon_id"}))
@Getter @Setter @NoArgsConstructor
public class FlightAddonPrice {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @ManyToOne(fetch = FetchType.LAZY, optional = false) @JoinColumn(name = "flight_id", nullable = false)
    private Flight flight;
    @ManyToOne(fetch = FetchType.LAZY, optional = false) @JoinColumn(name = "addon_id", nullable = false)
    private Addon addon;
    @Column(nullable = false, precision = 10, scale = 2)
    private BigDecimal price;
    @Column(nullable = false, length = 3)
    private String currency;
}
