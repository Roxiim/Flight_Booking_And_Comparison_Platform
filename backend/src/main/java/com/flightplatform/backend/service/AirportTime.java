package com.flightplatform.backend.service;

import com.flightplatform.backend.entity.Airport;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.zone.ZoneRules;
import java.util.List;

/** Resolves the platform's local airport wall times into instants for DST-safe duration checks. */
public final class AirportTime {
    private AirportTime() { }

    public static ZoneId zone(Airport airport) {
        String id = airport == null ? null : airport.getTimezone();
        return id == null || id.isBlank() ? ZoneOffset.UTC : ZoneId.of(id);
    }

    public static Instant toInstant(LocalDateTime localTime, Airport airport) {
        ZoneId zone = zone(airport);
        ZoneRules rules = zone.getRules();
        List<ZoneOffset> offsets = rules.getValidOffsets(localTime);
        if (offsets.size() == 1) return localTime.toInstant(offsets.getFirst());
        if (offsets.size() > 1) {
            // For the repeated fall-back hour choose the earlier offset deterministically.
            return localTime.toInstant(offsets.getFirst());
        }
        // A scheduled wall time in the spring-forward gap moves to the first valid local time.
        var transition = rules.getTransition(localTime);
        return transition.getDateTimeAfter().toInstant(transition.getOffsetAfter());
    }

    public static LocalDateTime atAirport(Instant instant, Airport airport) {
        return LocalDateTime.ofInstant(instant, zone(airport));
    }

    public static long durationMinutes(LocalDateTime departure, Airport origin,
                                       LocalDateTime arrival, Airport destination) {
        return java.time.Duration.between(toInstant(departure, origin), toInstant(arrival, destination)).toMinutes();
    }

    public static long connectionMinutes(LocalDateTime arrival, Airport connectionAirport,
                                         LocalDateTime departure) {
        return java.time.Duration.between(toInstant(arrival, connectionAirport),
                toInstant(departure, connectionAirport)).toMinutes();
    }
}
