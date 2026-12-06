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
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.*;
import java.util.stream.Collectors;

/**
 * Materializes schedule occurrences into ordinary, searchable and bookable flight rows.
 *
 * <p>C-03: each schedule is generated in its own short transaction (a failure rolls back only that schedule and
 * the flights of the others are visible as soon as they are committed). The add-on and service catalogs are read
 * once per run, and new flights are inserted without per-flight lookup queries, so Hibernate never auto-flushes a
 * growing session and the cost stays linear. The startup run is asynchronous and never overlaps the daily run.</p>
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class FlightScheduleGenerationService {
    private final FlightScheduleRepository scheduleRepository;
    private final FlightRepository flightRepository;
    private final FlightFareRepository fareRepository;
    private final AircraftSeatRepository aircraftSeatRepository;
    private final AddonRepository addonRepository;
    private final ServiceRepository serviceRepository;
    private final FlightSegmentRepository segmentRepository;
    private final FlightAddonPriceRepository addonPriceRepository;
    private final FlightServiceRepository flightServiceRepository;
    private final BookingFlightRepository bookingFlightRepository;
    private final org.springframework.transaction.PlatformTransactionManager transactionManager;
    @jakarta.persistence.PersistenceContext
    private jakarta.persistence.EntityManager entityManager;

    @Value("${flight.schedules.horizon-days:120}")
    private int horizonDays;

    private final java.util.concurrent.atomic.AtomicBoolean running = new java.util.concurrent.atomic.AtomicBoolean(false);

    /** Runs in the background so that startup is not blocked; flights appear schedule by schedule. */
    @org.springframework.scheduling.annotation.Async
    @EventListener(ApplicationReadyEvent.class)
    public void generateOnStartup() {
        generateUpcoming();
    }

    @Scheduled(cron = "${flight.schedules.cron:0 0 2 * * *}")
    public void generateDaily() {
        generateUpcoming();
    }

    /** Catalog snapshot shared by every flight of one run. */
    private record Catalog(List<Long> globalServiceIds, List<PricedAddon> addons) { }
    private record PricedAddon(Long id, BigDecimal price) { }

    public int generateUpcoming() {
        if (!running.compareAndSet(false, true)) {
            log.info("Flight schedule generation is already running; skipping this trigger");
            return 0;
        }
        try {
            return generateAllSchedules();
        } finally {
            running.set(false);
        }
    }

    private int generateAllSchedules() {
        long started = System.nanoTime();
        LocalDate today = LocalDate.now(java.time.ZoneOffset.UTC);
        LocalDate lastDate = today.plusDays(Math.clamp(horizonDays, 30, 365));
        TransactionTemplate readOnly = new TransactionTemplate(transactionManager);
        readOnly.setReadOnly(true);
        List<Long> scheduleIds = readOnly.execute(status -> scheduleRepository.findByActiveTrue().stream().map(FlightSchedule::getId).toList());
        if (scheduleIds == null || scheduleIds.isEmpty()) return 0;
        Catalog catalog = readOnly.execute(status -> loadCatalog());

        TransactionTemplate perSchedule = new TransactionTemplate(transactionManager);
        perSchedule.setPropagationBehavior(TransactionTemplate.PROPAGATION_REQUIRES_NEW);
        int created = 0, failed = 0;
        for (Long scheduleId : scheduleIds) {
            try {
                Integer count = perSchedule.execute(status -> generateForSchedule(scheduleId, catalog));
                created += count == null ? 0 : count;
            } catch (RuntimeException ex) {
                failed++;
                log.error("Schedule {} could not be materialized; its flights were rolled back: {}", scheduleId, ex.getMessage());
            }
        }
        long seconds = java.time.Duration.ofNanos(System.nanoTime() - started).toSeconds();
        if (created > 0 || failed > 0) {
            log.info("Materialized {} fictional scheduled flight instances through {} from {} schedule(s) in {} s ({} failed)",
                    created, lastDate, scheduleIds.size(), seconds, failed);
        }
        return created;
    }

    private Catalog loadCatalog() {
        return new Catalog(
                serviceRepository.findByAirlineIsNullOrderByNameAsc().stream().map(com.flightplatform.backend.entity.Service::getId).toList(),
                addonRepository.findAll().stream().filter(a -> a.getPrice() != null && a.getPrice().signum() > 0)
                        .map(a -> new PricedAddon(a.getId(), a.getPrice())).toList());
    }

    /**
     * One schedule, one transaction: only inserts inside the date loop.
     * M-3: the schedule row is locked first, so an admin's change and this run never interleave for the same
     * schedule, and the dates already generated are read from the database after the lock (not from a snapshot
     * taken at the start of the run), so a date created by the admin meanwhile is never inserted twice.
     */
    private int generateForSchedule(Long scheduleId, Catalog catalog) {
        FlightSchedule schedule = scheduleRepository.findByIdForUpdate(scheduleId).orElse(null);
        if (schedule == null || !schedule.isActive()) return 0;
        if (!isValid(schedule)) {
            log.warn("Skipping invalid fictional flight schedule {}", schedule.getScheduleKey());
            return 0;
        }
        if (!hasSeats(schedule)) {
            log.warn("Skipping schedule {} because its aircraft has no seat inventory", schedule.getScheduleKey());
            return 0;
        }
        String currency = schedule.getCurrency() == null || schedule.getCurrency().isBlank()
                ? "EUR" : schedule.getCurrency().trim().toUpperCase(Locale.ROOT);
        List<LocalDate> dates = window(schedule);
        if (dates.isEmpty()) return 0;
        Set<LocalDate> existing = new HashSet<>(flightRepository.findScheduleDates(schedule.getId(), dates.getFirst(), dates.getLast()));
        int created = 0;
        for (LocalDate date : dates) {
            if (existing.contains(date)) continue;
            Flight flight = materialize(schedule, date);
            entityManager.persist(flight);
            for (Long serviceId : catalog.globalServiceIds()) {
                com.flightplatform.backend.entity.FlightService association = new com.flightplatform.backend.entity.FlightService();
                association.setId(new FlightServiceId(flight.getId(), serviceId));
                association.setFlight(flight);
                association.setService(entityManager.getReference(com.flightplatform.backend.entity.Service.class, serviceId));
                entityManager.persist(association);
            }
            createBaseFare(schedule, date, flight);
            for (PricedAddon priced : "EUR".equals(currency) ? catalog.addons() : List.<PricedAddon>of()) { // P-11: EUR catalog only on EUR fares
                FlightAddonPrice offer = new FlightAddonPrice();
                offer.setFlight(flight);
                offer.setAddon(entityManager.getReference(Addon.class, priced.id()));
                offer.setPrice(priced.price());
                offer.setCurrency(currency);
                entityManager.persist(offer);
            }
            created++;
        }
        return created;
    }

    private boolean hasSeats(FlightSchedule schedule) {
        return aircraftSeatRepository.countByAircraft_Id(schedule.getAircraft().getId()) > 0
                && (schedule.getConnectionAircraft() == null
                || aircraftSeatRepository.countByAircraft_Id(schedule.getConnectionAircraft().getId()) > 0);
    }

    /**
     * The dates the schedule operates on inside the generation horizon, in the origin airport's calendar.
     * Today's occurrence is skipped once its departure time has passed.
     */
    private List<LocalDate> window(FlightSchedule schedule) {
        LocalDate today = LocalDate.now(AirportTime.zone(schedule.getOriginAirport()));
        LocalDate last = today.plusDays(Math.clamp(horizonDays, 30, 365));
        LocalDate from = schedule.getEffectiveStartDate().isAfter(today) ? schedule.getEffectiveStartDate() : today;
        LocalDate to = schedule.getEffectiveEndDate() != null && schedule.getEffectiveEndDate().isBefore(last)
                ? schedule.getEffectiveEndDate() : last;
        List<LocalDate> dates = new ArrayList<>();
        Instant now = Instant.now();
        for (LocalDate date = from; !date.isAfter(to); date = date.plusDays(1)) {
            if (!schedule.operatesOn(date)) continue;
            if (date.equals(today) && !AirportTime.toInstant(LocalDateTime.of(date, schedule.getDepartureTime()),
                    schedule.getOriginAirport()).isAfter(now)) continue;
            dates.add(date);
        }
        return dates;
    }

    // ------------------------------------------------------------------ M-3: schedule changes (D12)

    /** Which parts of a schedule changed; a recurrence change is seen per date through operatesOn. */
    public record Change(boolean times, boolean aircraft, boolean price) {
        public static final Change NONE = new Change(false, false, false);
        public static final Change ALL = new Change(true, true, true);
        boolean any() { return times || aircraft || price; }
    }

    /** What a change does to the schedule's future flights (also what the confirmation dialog shows). */
    public record Impact(int created, int updated, int removed, int kept, int unchanged, List<LocalDate> nextDates) { }

    private record Plan(List<Flight> update, List<Flight> remove, Set<Long> withExpiredHolds,
                        int kept, int unchanged, int create) { }

    /**
     * Read-only: what applying {@code target} (a transient copy holding the new settings) would do to the
     * flights already generated for {@code scheduleId} (null for a new schedule).
     */
    public Impact preview(FlightSchedule target, Long scheduleId, Change change) {
        LocalDate today = LocalDate.now(AirportTime.zone(target.getOriginAirport()));
        List<Flight> flights = scheduleId == null ? List.of()
                : flightRepository.findBySchedule_IdInAndScheduleDateBetween(List.of(scheduleId), today.minusDays(1), LocalDate.of(9999, 12, 31));
        Plan plan = plan(target, flights, change);
        return new Impact(plan.create(), plan.update().size(), plan.remove().size(), plan.kept(), plan.unchanged(), nextDates(target, 10));
    }

    /**
     * Applies the current state of a managed, already saved schedule to its future flights, in the caller's
     * transaction (one transaction per schedule). Flights with bookings (other than expired holds), flights edited
     * by hand, flights that are no longer SCHEDULED and past flights are never touched. The other flights are
     * updated in place (times, aircraft, base price); dates the schedule no longer operates on are deleted, and
     * missing dates in the horizon are generated.
     */
    public Impact synchronize(FlightSchedule schedule, Change change) {
        FlightSchedule locked = scheduleRepository.findByIdForUpdate(schedule.getId()).orElseThrow();
        LocalDate today = LocalDate.now(AirportTime.zone(locked.getOriginAirport()));
        List<Flight> flights = flightRepository.findScheduleFlightsForUpdate(locked.getId(), today.minusDays(1));
        Plan plan = plan(locked, flights, change);
        for (Flight flight : plan.update()) updateInPlace(locked, flight, change, plan.withExpiredHolds().contains(flight.getId()));
        List<Long> delete = new ArrayList<>();
        for (Flight flight : plan.remove()) {
            if (plan.withExpiredHolds().contains(flight.getId())) {
                // An expired hold still references the flight (booking history): it is cancelled, not deleted.
                flight.setStatus(FlightStatus.CANCELLED);
            } else {
                delete.add(flight.getId());
            }
        }
        entityManager.flush();
        if (!delete.isEmpty()) {
            plan.remove().stream().filter(f -> delete.contains(f.getId())).forEach(entityManager::detach);
            for (int i = 0; i < delete.size(); i += 500) {
                List<Long> batch = delete.subList(i, Math.min(delete.size(), i + 500));
                addonPriceRepository.deleteAllForFlights(batch);
                flightServiceRepository.deleteAllForFlights(batch);
                fareRepository.deleteAllForFlights(batch);
                segmentRepository.deleteAllForFlights(batch);
                flightRepository.deleteAllByIdIn(batch);
            }
        }
        int created = locked.isActive() ? generateForSchedule(locked.getId(), loadCatalog()) : 0;
        log.info("Schedule {} changed: {} created, {} updated, {} removed, {} kept", locked.getScheduleKey(),
                created, plan.update().size(), plan.remove().size(), plan.kept());
        return new Impact(created, plan.update().size(), plan.remove().size(), plan.kept(), plan.unchanged(), nextDates(locked, 10));
    }

    private Plan plan(FlightSchedule target, List<Flight> flights, Change change) {
        Map<Long, Set<BookingStatus>> bookings = new HashMap<>();
        List<Long> ids = flights.stream().map(Flight::getId).toList();
        for (int i = 0; i < ids.size(); i += 500) {
            for (Object[] row : bookingFlightRepository.findBookingStatusesForFlights(ids.subList(i, Math.min(ids.size(), i + 500)))) {
                bookings.computeIfAbsent((Long) row[0], k -> EnumSet.noneOf(BookingStatus.class)).add((BookingStatus) row[1]);
            }
        }
        Instant now = Instant.now();
        List<Flight> update = new ArrayList<>(), remove = new ArrayList<>();
        Set<Long> withExpiredHolds = new HashSet<>();
        int kept = 0, unchanged = 0;
        for (Flight flight : flights) {
            boolean departed = flight.getDepartureTimeUtc() != null
                    ? !flight.getDepartureTimeUtc().toInstant(ZoneOffset.UTC).isAfter(now)
                    : !AirportTime.toInstant(flight.getDepartureTime(), flight.getOriginAirport()).isAfter(now);
            if (departed) continue; // past flights are never touched
            boolean operates = target.operatesOn(flight.getScheduleDate());
            if (operates && !change.any()) { unchanged++; continue; }
            Set<BookingStatus> statuses = bookings.getOrDefault(flight.getId(), Set.of());
            boolean booked = statuses.stream().anyMatch(status -> status != BookingStatus.EXPIRED);
            boolean sameShape = flight.getSegments().size() == (target.getConnectionAirport() == null ? 1 : 2);
            if (booked || flight.isScheduleDetached() || flight.getStatus() != FlightStatus.SCHEDULED || !sameShape) { kept++; continue; }
            if (!statuses.isEmpty()) withExpiredHolds.add(flight.getId());
            (operates ? update : remove).add(flight);
        }
        int create = 0;
        if (target.isActive() && isValid(target) && hasSeats(target)) {
            Set<LocalDate> existing = flights.stream().map(Flight::getScheduleDate).collect(Collectors.toSet());
            create = (int) window(target).stream().filter(date -> !existing.contains(date)).count();
        }
        return new Plan(update, remove, withExpiredHolds, kept, unchanged, create);
    }

    private void updateInPlace(FlightSchedule schedule, Flight flight, Change change, boolean hasExpiredHolds) {
        Flight expected = materialize(schedule, flight.getScheduleDate());
        flight.setAircraft(expected.getAircraft());
        flight.setDepartureTime(expected.getDepartureTime());
        flight.setArrivalTime(expected.getArrivalTime());
        flight.setDepartureTimeUtc(expected.getDepartureTimeUtc());
        flight.setArrivalTimeUtc(expected.getArrivalTimeUtc());
        for (int i = 0; i < flight.getSegments().size(); i++) {
            FlightSegment current = flight.getSegments().get(i), wanted = expected.getSegments().get(i);
            current.setAircraft(wanted.getAircraft());
            current.setDepartureTime(wanted.getDepartureTime());
            current.setArrivalTime(wanted.getArrivalTime());
            current.setDepartureTimeUtc(wanted.getDepartureTimeUtc());
            current.setArrivalTimeUtc(wanted.getArrivalTimeUtc());
        }
        if (change.price()) {
            for (FlightFare fare : flight.getFares()) {
                if (!fare.isBaseTicket()) continue;
                fare.setPrice(calculateStableScheduledPrice(schedule, flight.getScheduleDate()));
                // Fare conditions are not snapshotted by bookings; keep them on fares an expired hold referenced.
                if (!hasExpiredHolds) fare.setRefundAllowed(schedule.isRefundAllowed());
            }
        }
    }

    /** The next {@code limit} dates the schedule operates on, from today (not limited by the horizon). */
    public List<LocalDate> nextDates(FlightSchedule schedule, int limit) {
        List<LocalDate> dates = new ArrayList<>();
        if (!schedule.isActive() || schedule.getEffectiveStartDate() == null || schedule.getRecurrenceType() == null) return dates;
        LocalDate today = LocalDate.now(AirportTime.zone(schedule.getOriginAirport()));
        LocalDate date = schedule.getEffectiveStartDate().isAfter(today) ? schedule.getEffectiveStartDate() : today;
        LocalDate stop = schedule.getEffectiveEndDate() != null ? schedule.getEffectiveEndDate() : date.plusYears(2);
        for (; !date.isAfter(stop) && dates.size() < limit; date = date.plusDays(1)) {
            if (schedule.operatesOn(date)) dates.add(date);
        }
        return dates;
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
        fare.setRefundAllowed(schedule.isRefundAllowed()); // C-16: refundable demo schedules
        fare.setSeedKey(fareSeedKey(schedule.getScheduleKey(), date));
        entityManager.persist(fare);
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

    static boolean isValid(FlightSchedule schedule) {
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
