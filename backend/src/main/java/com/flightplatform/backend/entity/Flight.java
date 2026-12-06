package com.flightplatform.backend.entity;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import java.time.LocalDateTime;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import org.hibernate.annotations.Formula;

@Entity @Table(name = "flights") @Getter @Setter @NoArgsConstructor
public class Flight {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) private Long id;
    @ManyToOne(fetch = FetchType.LAZY, optional = false) @JoinColumn(name = "airline_id", nullable = false) private Airline airline;
    @ManyToOne(fetch = FetchType.LAZY, optional = false) @JoinColumn(name = "aircraft_id", nullable = false) private Aircraft aircraft;
    @ManyToOne(fetch = FetchType.LAZY, optional = false) @JoinColumn(name = "origin_airport_id", nullable = false) private Airport originAirport;
    @ManyToOne(fetch = FetchType.LAZY, optional = false) @JoinColumn(name = "destination_airport_id", nullable = false) private Airport destinationAirport;
    @Column(name = "flight_number", nullable = false, length = 20) private String flightNumber;
    @Column(name = "departure_time", nullable = false) private LocalDateTime departureTime;
    @Column(name = "arrival_time", nullable = false) private LocalDateTime arrivalTime;
    @Column(name = "number_of_stops") private Integer numberOfStops;
    @Column(name = "itinerary_complete", nullable = false) private boolean itineraryComplete;
    @Column(name = "seed_key", unique = true, length = 80) private String seedKey;
    @ManyToOne(fetch = FetchType.LAZY) @JoinColumn(name = "schedule_id") private FlightSchedule schedule;
    @Column(name = "schedule_date") private LocalDate scheduleDate;
    @Column(name = "generated_at") private LocalDateTime generatedAt;
    /** M-3 (V12): edited by hand after generation; schedule changes leave it as it is. */
    @Column(name = "schedule_detached", nullable = false) private boolean scheduleDetached;
    @Column(name = "departure_time_utc") private LocalDateTime departureTimeUtc;
    @Column(name = "arrival_time_utc") private LocalDateTime arrivalTimeUtc;
    @Formula("TIMESTAMPDIFF(MINUTE, departure_time, arrival_time)") private Long durationMinutes;
    @Enumerated(EnumType.STRING) @Column private FlightStatus status;
    @OneToMany(mappedBy = "flight", cascade = CascadeType.ALL, orphanRemoval = true)
    @OrderBy("sequenceNumber ASC") private List<FlightSegment> segments = new ArrayList<>();
    @OneToMany(mappedBy = "flight") private List<FlightFare> fares = new ArrayList<>();
    @OneToMany(mappedBy = "flight") private List<FlightService> flightServices = new ArrayList<>();
    @OneToMany(mappedBy = "flight", cascade = CascadeType.ALL, orphanRemoval = true)
    private List<FlightAddonPrice> addonPrices = new ArrayList<>();
}
