package com.flightplatform.backend.service;

import com.flightplatform.backend.entity.*;
import com.flightplatform.backend.repository.*;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.*;
import java.util.stream.Collectors;

/** Materializes schedule occurrences into ordinary, searchable and bookable flight rows. */
@Service
@RequiredArgsConstructor
@Slf4j
public class FlightScheduleGenerationService {
    private final FlightScheduleRepository scheduleRepository;
    private final FlightRepository flightRepository;
    private final FlightFareRepository fareRepository;
    private final FlightAddonPricingService addonPricingService;
    private final AircraftSeatRepository aircraftSeatRepository;
    private final FlightServiceAssociationService flightServiceAssociationService;

    @Value("${flight.schedules.horizon-days:120}")
    private int horizonDays;

    @EventListener(ApplicationReadyEvent.class)
    @Transactional
    public void generateOnStartup() {
        generateUpcoming();
    }

    @Scheduled(cron = "${flight.schedules.cron:0 0 2 * * *}")
    @Transactional
    public void generateDaily() {
        generateUpcoming();
    }

    @Transactional
    public int generateUpcoming() {
        LocalDate today = LocalDate.now(java.time.ZoneOffset.UTC);
        LocalDate lastDate = today.plusDays(Math.clamp(horizonDays, 30, 365));
        List<FlightSchedule> schedules = scheduleRepository.findByActiveTrue();
        if (schedules.isEmpty()) return 0;

        Set<Long> scheduleIds = schedules.stream().map(FlightSchedule::getId).collect(Collectors.toSet());
        Map<String, Flight> existing = flightRepository.findBySchedule_IdInAndScheduleDateBetween(
                        scheduleIds, today.minusDays(1), lastDate.plusDays(1)).stream()
                .collect(Collectors.toMap(f -> key(f.getSchedule().getId(), f.getScheduleDate()), f -> f));
        int created = 0;

        for (FlightSchedule schedule : schedules) {
            LocalDate scheduleToday = LocalDate.now(AirportTime.zone(schedule.getOriginAirport()));
            LocalDate scheduleLastDate = scheduleToday.plusDays(Math.clamp(horizonDays, 30, 365));
            if (!isValid(schedule)) {
                log.warn("Skipping invalid fictional flight schedule {}", schedule.getScheduleKey());
                continue;
            }
            if (aircraftSeatRepository.countByAircraft_Id(schedule.getAircraft().getId()) == 0
                    || (schedule.getConnectionAircraft() != null
                    && aircraftSeatRepository.countByAircraft_Id(schedule.getConnectionAircraft().getId()) == 0)) {
                log.warn("Skipping schedule {} because its aircraft has no seat inventory", schedule.getScheduleKey());
                continue;
            }
            LocalDate from = schedule.getEffectiveStartDate().isAfter(scheduleToday) ? schedule.getEffectiveStartDate() : scheduleToday;
            LocalDate to = schedule.getEffectiveEndDate() != null && schedule.getEffectiveEndDate().isBefore(scheduleLastDate)
                    ? schedule.getEffectiveEndDate() : scheduleLastDate;
            for (LocalDate date = from; !date.isAfter(to); date = date.plusDays(1)) {
                if (!schedule.operatesOn(date) || existing.containsKey(key(schedule.getId(), date))) continue;
                Flight flight = materialize(schedule, date);
                Flight saved = flightRepository.save(flight);
                flightServiceAssociationService.attachGlobalServicesToFlight(saved.getId());
                createBaseFare(schedule, date, saved);
                addonPricingService.provisionForFlight(saved, schedule.getCurrency());
                existing.put(key(schedule.getId(), date), saved);
                created++;
            }
        }
        if (created > 0) log.info("Materialized {} fictional scheduled flight instances through {}", created, lastDate);
        return created;
    }

    private Flight materialize(FlightSchedule schedule, LocalDate date) {
        Instant firstDepartureInstant = AirportTime.toInstant(LocalDateTime.of(date, schedule.getDepartureTime()), schedule.getOriginAirport());
        LocalDateTime firstDeparture = AirportTime.atAirport(firstDepartureInstant, schedule.getOriginAirport());
        boolean connecting = schedule.getConnectionAirport() != null;
        Airport firstDestination = connecting ? schedule.getConnectionAirport() : schedule.getDestinationAirport();
        Instant firstArrivalInstant = firstDepartureInstant.plusSeconds(schedule.getFirstLegDurationMinutes() * 60L);
        LocalDateTime firstArrival = AirportTime.atAirport(firstArrivalInstant, firstDestination);

        FlightSegment first = segment(schedule, 1, schedule.getAirline(), schedule.getAircraft(),
                schedule.getOriginAirport(), firstDestination, schedule.getFlightNumber(),
                firstDeparture, firstArrival, firstDepartureInstant, firstArrivalInstant);
        List<FlightSegment> segments = new ArrayList<>(2);
        segments.add(first);
        Instant finalArrivalInstant = firstArrivalInstant;
        LocalDateTime finalArrival = firstArrival;
        String itineraryNumber = schedule.getFlightNumber();

        if (connecting) {
            Instant secondDepartureInstant = firstArrivalInstant.plusSeconds(schedule.getLayoverMinutes() * 60L);
            LocalDateTime secondDeparture = AirportTime.atAirport(secondDepartureInstant, schedule.getConnectionAirport());
            finalArrivalInstant = secondDepartureInstant.plusSeconds(schedule.getSecondLegDurationMinutes() * 60L);
            finalArrival = AirportTime.atAirport(finalArrivalInstant, schedule.getDestinationAirport());
            FlightSegment second = segment(schedule, 2, schedule.getConnectionAirline(), schedule.getConnectionAircraft(),
                    schedule.getConnectionAirport(), schedule.getDestinationAirport(), schedule.getConnectionFlightNumber(),
                    secondDeparture, finalArrival, secondDepartureInstant, finalArrivalInstant);
            segments.add(second);
            itineraryNumber = schedule.getFlightNumber() + "-" + schedule.getConnectionFlightNumber();
        }

        Flight flight = new Flight();
        flight.setAirline(schedule.getAirline());
        flight.setAircraft(schedule.getAircraft());
        flight.setOriginAirport(schedule.getOriginAirport());
        flight.setDestinationAirport(schedule.getDestinationAirport());
        flight.setFlightNumber(itineraryNumber.length() <= 20 ? itineraryNumber : schedule.getFlightNumber());
        flight.setDepartureTime(firstDeparture);
        flight.setArrivalTime(finalArrival);
        flight.setDepartureTimeUtc(LocalDateTime.ofInstant(firstDepartureInstant, ZoneOffset.UTC));
        flight.setArrivalTimeUtc(LocalDateTime.ofInstant(finalArrivalInstant, ZoneOffset.UTC));
        flight.setNumberOfStops(segments.size() - 1);
        flight.setItineraryComplete(true);
        flight.setStatus(FlightStatus.SCHEDULED);
        flight.setSchedule(schedule);
        flight.setScheduleDate(date);
        flight.setGeneratedAt(LocalDateTime.now());
        flight.setSeedKey("SCHED-" + schedule.getScheduleKey() + "-" + date);
        segments.forEach(segment -> { segment.setFlight(flight); flight.getSegments().add(segment); });
        return flight;
    }

    private static FlightSegment segment(FlightSchedule schedule, int sequence, Airline airline, Aircraft aircraft,
                                         Airport origin, Airport destination, String number,
                                         LocalDateTime departure, LocalDateTime arrival,
                                         Instant departureInstant, Instant arrivalInstant) {
        FlightSegment segment = new FlightSegment();
        segment.setSequenceNumber(sequence);
        segment.setAirline(airline);
        segment.setAircraft(aircraft);
        segment.setOriginAirport(origin);
        segment.setDestinationAirport(destination);
        segment.setFlightNumber(number);
        segment.setDepartureTime(departure);
        segment.setArrivalTime(arrival);
        segment.setDepartureTimeUtc(LocalDateTime.ofInstant(departureInstant, ZoneOffset.UTC));
        segment.setArrivalTimeUtc(LocalDateTime.ofInstant(arrivalInstant, ZoneOffset.UTC));
        return segment;
    }

    private void createBaseFare(FlightSchedule schedule, LocalDate date, Flight flight) {
        FlightFare fare = new FlightFare();
        fare.setFlight(flight);
        fare.setFareName("Base ticket");
        fare.setPrice(calculateStableScheduledPrice(schedule, date));
        fare.setCurrency(schedule.getCurrency());
        fare.setBaseTicket(true);
        fare.setPersonalItemIncluded(true);
        fare.setPersonalItemLengthCm(40);
        fare.setPersonalItemWidthCm(30);
        fare.setPersonalItemHeightCm(20);
        fare.setCabinBagIncluded(false);
        fare.setCheckedBagsIncluded(0);
        fare.setChangesAllowed(false);
        fare.setRefundAllowed(false);
        fare.setSeedKey(fareSeedKey(schedule.getScheduleKey(), date));
        fareRepository.save(fare);
    }

    private static BigDecimal calculateStableScheduledPrice(FlightSchedule schedule, LocalDate departureDate) {
        BigDecimal variance = schedule.getPriceVariationPercent().divide(new BigDecimal("100"), 6, RoundingMode.HALF_UP);
        int daysToDeparture = (int) Math.max(0, Math.min(120, java.time.temporal.ChronoUnit.DAYS.between(LocalDate.now(), departureDate)));
        BigDecimal leadDemand = BigDecimal.valueOf((120 - daysToDeparture) / 120.0 * 0.30);
        BigDecimal weekendDemand = departureDate.getDayOfWeek().getValue() >= 5 ? new BigDecimal("0.30") : new BigDecimal("0.05");
        BigDecimal seasonalDemand = departureDate.getMonthValue() == 7 || departureDate.getMonthValue() == 8
                || departureDate.getMonthValue() == 12 ? new BigDecimal("0.30") : BigDecimal.ZERO;
        BigDecimal demand = leadDemand.add(weekendDemand).add(seasonalDemand).subtract(new BigDecimal("0.25"));
        BigDecimal factor = BigDecimal.ONE.add(variance.multiply(demand));
        return schedule.getBaseFarePrice().multiply(factor).max(new BigDecimal("10.00")).setScale(2, RoundingMode.HALF_UP);
    }

    private static boolean isValid(FlightSchedule schedule) {
        if (schedule.getScheduleKey() == null || schedule.getFlightNumber() == null || schedule.getFlightNumber().isBlank()
                || schedule.getRecurrenceType() == null || schedule.getPriceVariationPercent() == null
                || schedule.getCurrency() == null || schedule.getAirline() == null || schedule.getAircraft() == null
                || schedule.getOriginAirport() == null || schedule.getDestinationAirport() == null
                || schedule.getDepartureTime() == null || schedule.getEffectiveStartDate() == null
                || schedule.getBaseFarePrice() == null || schedule.getBaseFarePrice().signum() < 0
                || !schedule.getAircraft().getAirline().getId().equals(schedule.getAirline().getId())
                || schedule.getOriginAirport().getId().equals(schedule.getDestinationAirport().getId())
                || schedule.getFirstLegDurationMinutes() <= 0) return false;
        if (schedule.getRecurrenceType() == ScheduleRecurrenceType.WEEKLY && schedule.getOperatingDays().isEmpty()) return false;
        if (schedule.getRecurrenceType() == ScheduleRecurrenceType.INTERVAL
                && (schedule.getRecurrenceIntervalDays() == null || schedule.getRecurrenceIntervalDays() <= 0)) return false;
        if (schedule.getEffectiveEndDate() != null && schedule.getEffectiveEndDate().isBefore(schedule.getEffectiveStartDate())) return false;
        if (schedule.getConnectionAirport() != null) {
            return schedule.getConnectionAirline() != null && schedule.getConnectionAircraft() != null
                    && schedule.getConnectionFlightNumber() != null && schedule.getLayoverMinutes() >= 30
                    && schedule.getLayoverMinutes() <= 1440 && schedule.getSecondLegDurationMinutes() > 0
                    && schedule.getConnectionAircraft().getAirline().getId().equals(schedule.getConnectionAirline().getId())
                    && !schedule.getConnectionAirport().getId().equals(schedule.getOriginAirport().getId())
                    && !schedule.getConnectionAirport().getId().equals(schedule.getDestinationAirport().getId());
        }
        return schedule.getSecondLegDurationMinutes() == 0 && schedule.getLayoverMinutes() == 0;
    }

    private static String key(Long scheduleId, LocalDate date) {
        return scheduleId + ":" + date;
    }

    private static String fareSeedKey(String scheduleKey, LocalDate date) {
        if (scheduleKey.length() <= 78) return "SCHED-FARE-" + scheduleKey + "-" + date;
        try {
            byte[] digest = java.security.MessageDigest.getInstance("SHA-256").digest(scheduleKey.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            String suffix = java.util.HexFormat.of().formatHex(digest, 0, 6);
            return "SCHED-FARE-" + scheduleKey.substring(0, 61) + "-" + suffix + "-" + date;
        } catch (java.security.NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 is unavailable", ex);
        }
    }
}
