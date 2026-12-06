package com.flightplatform.backend.entity;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

/** V14: what a passenger confirmed at check-in. The document is stored only for international directions (D-CI-9: masked outside check-in). */
@Entity @Table(name = "checkin_passengers", uniqueConstraints =
        @UniqueConstraint(name = "uk_checkin_passenger", columnNames = {"checkin_id", "passenger_id"}))
@Getter @Setter @NoArgsConstructor
public class CheckinPassenger {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) private Long id;
    @ManyToOne(fetch = FetchType.LAZY, optional = false) @JoinColumn(name = "checkin_id", nullable = false) private Checkin checkin;
    @ManyToOne(fetch = FetchType.LAZY, optional = false) @JoinColumn(name = "passenger_id", nullable = false) private Passenger passenger;
    @Column(name = "details_confirmed_at") private LocalDateTime detailsConfirmedAt;
    @Enumerated(EnumType.STRING) @Column(name = "document_type") private DocumentType documentType;
    @Column(name = "document_number", length = 30) private String documentNumber;
    @Column(length = 2) private String nationality;
    @Column(name = "issuing_country", length = 2) private String issuingCountry;
    @Column(name = "document_expiry") private LocalDate documentExpiry;
}
