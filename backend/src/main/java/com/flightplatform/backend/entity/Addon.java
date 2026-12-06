package com.flightplatform.backend.entity;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import java.math.BigDecimal;

@Entity @Table(name = "addons") @Getter @Setter @NoArgsConstructor
public class Addon {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) private Long id;
    @Column(nullable = false, length = 100) private String name;
    @Column(length = 255) private String description;
    @Column(nullable = false, precision = 10, scale = 2) private BigDecimal price;
    @Column(length = 3) private String currency;
    @Column(name = "seed_key", unique = true, length = 80) private String seedKey;
    @Enumerated(EnumType.STRING) @Column(name = "addon_type", nullable = false)
    private AddonType addonType = AddonType.OTHER;
    @Column(name = "baggage_weight_kg") private Integer baggageWeightKg;
    /** V13: stable business code of a system add-on (e.g. PRIORITY_BOARDING); NULL for ordinary catalog add-ons. */
    @Column(unique = true, length = 40) private String code;
}
