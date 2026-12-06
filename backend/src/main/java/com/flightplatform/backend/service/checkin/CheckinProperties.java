package com.flightplatform.backend.service.checkin;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Online check-in settings (docs/features/checkin-design.md §3.8). {@code nationalIdCountries} is the configurable list
 * of D-CI-10: a NATIONAL_ID is accepted only when both ends of every segment are in one of these countries
 * (EU, EEA and Switzerland by default).
 */
@ConfigurationProperties("checkin")
public record CheckinProperties(
        @DefaultValue("24") int openHoursBeforeDeparture,
        @DefaultValue("30") int priorityOpenDaysBeforeDeparture,
        @DefaultValue("60") int closeMinutesBeforeDeparture,
        @DefaultValue("10") int seatHoldMinutes,
        @DefaultValue("30") int sessionMinutes,
        @DefaultValue("40") int boardingMinutesBeforeDeparture,
        @DefaultValue({"AT", "BE", "BG", "HR", "CY", "CZ", "DK", "EE", "FI", "FR", "DE", "GR", "HU", "IE", "IT", "LV", "LT",
                "LU", "MT", "NL", "PL", "PT", "RO", "SK", "SI", "ES", "SE", "IS", "LI", "NO", "CH"}) List<String> nationalIdCountries) {

    public static CheckinProperties defaults() {
        return new CheckinProperties(24, 30, 60, 10, 30, 40, List.of("AT", "BE", "BG", "HR", "CY", "CZ", "DK", "EE", "FI", "FR", "DE",
                "GR", "HU", "IE", "IT", "LV", "LT", "LU", "MT", "NL", "PL", "PT", "RO", "SK", "SI", "ES", "SE", "IS", "LI", "NO", "CH"));
    }

    public Set<String> nationalIdCountrySet() {
        return nationalIdCountries.stream().map(code -> code.trim().toUpperCase(java.util.Locale.ROOT)).collect(Collectors.toSet());
    }
}
