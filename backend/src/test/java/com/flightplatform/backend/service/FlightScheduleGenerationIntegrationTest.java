package com.flightplatform.backend.service;

import com.flightplatform.backend.BackendApplication;
import com.flightplatform.backend.entity.*;
import com.flightplatform.backend.repository.*;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.scheduling.annotation.Async;
import org.springframework.scheduling.annotation.EnableAsync;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Audit 01 / C-03: schedule materialization commits per schedule, does not block startup and scales linearly.
 * Not @Transactional on purpose: the generator manages its own transactions and the test checks what was committed.
 */
@SpringBootTest
class FlightScheduleGenerationIntegrationTest {
    private static final AtomicInteger CODES = new AtomicInteger(15_000);

    @Autowired FlightScheduleGenerationService generator;
    @Autowired FlightScheduleRepository scheduleRepository;
    @Autowired FlightRepository flightRepository;
    @Autowired FlightFareRepository fareRepository;
    @Autowired FlightFareService fareService;
    @Autowired com.flightplatform.backend.service.FlightService flightService;
    @Autowired AirlineRepository airlineRepository;
    @Autowired AircraftRepository aircraftRepository;
    @Autowired AircraftSeatRepository aircraftSeatRepository;
    @Autowired AirportRepository airportRepository;
    @Autowired org.springframework.transaction.PlatformTransactionManager transactionManager;
    @Autowired jakarta.persistence.EntityManagerFactory entityManagerFactory;
    @Autowired AddonRepository addonRepository;
    @Autowired ServiceRepository serviceRepository;

    private final List<Long> createdSchedules = new ArrayList<>();

    @AfterEach
    void deactivateTestSchedules() {
        // Other Spring contexts in this JVM regenerate active schedules on startup; keep them inactive afterwards.
        for (Long id : createdSchedules) scheduleRepository.findById(id).ifPresent(s -> { s.setActive(false); scheduleRepository.save(s); });
    }

    @Test
    void aFailingScheduleDoesNotRollBackTheOthers() {
        Airline airline = airline(); Aircraft aircraft = aircraft(airline);
        FlightSchedule healthy = schedule(airline, aircraft, "HEALTHY");
        FlightSchedule broken = schedule(airline, aircraft, "BROKEN");
        // A fare that already owns the seed key the generator will use for the broken schedule's 3rd day.
        blockFareSeedKey(airline, aircraft, "SCHED-FARE-" + broken.getScheduleKey() + "-" + LocalDate.now().plusDays(2));

        assertDoesNotThrow(() -> generator.generateUpcoming());

        assertTrue(flightRepository.countBySchedule_Id(healthy.getId()) > 100, "the healthy schedule must be committed");
        assertEquals(0, flightRepository.countBySchedule_Id(broken.getId()), "the broken schedule is rolled back on its own");
    }

    // C-16: a schedule can produce refundable base tickets, so the demo data can show cancel + refund.
    @Test
    void refundableScheduleGeneratesRefundableBaseTickets() {
        Airline airline = airline(); Aircraft aircraft = aircraft(airline);
        FlightSchedule refundable = schedule(airline, aircraft, "REFUNDABLE");
        refundable.setRefundAllowed(true); refundable = scheduleRepository.save(refundable);
        FlightSchedule standard = schedule(airline, aircraft, "STANDARD");

        generator.generateUpcoming();

        Long refundableId = refundable.getId(), standardId = standard.getId();
        var tx = new org.springframework.transaction.support.TransactionTemplate(transactionManager);
        tx.setReadOnly(true);
        java.util.Map<Long, List<Boolean>> refundByschedule = tx.execute(status -> fareRepository.findAll().stream()
                .filter(f -> f.isBaseTicket() && f.getFlight().getSchedule() != null)
                .collect(java.util.stream.Collectors.groupingBy(f -> f.getFlight().getSchedule().getId(),
                        java.util.stream.Collectors.mapping(f -> Boolean.TRUE.equals(f.getRefundAllowed()), java.util.stream.Collectors.toList()))));
        List<Boolean> refundableFares = refundByschedule.getOrDefault(refundableId, List.of());
        List<Boolean> standardFares = refundByschedule.getOrDefault(standardId, List.of());
        assertFalse(refundableFares.isEmpty());
        assertFalse(standardFares.isEmpty());
        assertTrue(refundableFares.stream().allMatch(Boolean::booleanValue), "refundable schedule must produce refundable base tickets");
        assertTrue(standardFares.stream().noneMatch(Boolean::booleanValue), "other schedules stay non-refundable");
    }

    // M-3: an admin's schedule change and the cron run never insert the same date twice and never fail each other.
    @Test
    void aScheduleChangeRunningWithTheDailyGenerationCreatesNoDuplicates() throws Exception {
        Airline airline = airline(); Aircraft aircraft = aircraft(airline);
        for (int round = 0; round < 3; round++) {
            FlightSchedule schedule = schedule(airline, aircraft, "RACE" + round);
            var tx = new org.springframework.transaction.support.TransactionTemplate(transactionManager);
            java.util.concurrent.CountDownLatch go = new java.util.concurrent.CountDownLatch(1);
            var pool = java.util.concurrent.Executors.newFixedThreadPool(2);
            try {
                var cron = pool.submit(() -> { go.await(); return generator.generateUpcoming(); });
                var admin = pool.submit(() -> { go.await(); return tx.execute(status -> generator.synchronize(
                        scheduleRepository.findById(schedule.getId()).orElseThrow(), FlightScheduleGenerationService.Change.ALL)); });
                go.countDown();
                cron.get(120, java.util.concurrent.TimeUnit.SECONDS);
                FlightScheduleGenerationService.Impact impact = admin.get(120, java.util.concurrent.TimeUnit.SECONDS); // must not fail
                assertNotNull(impact);
            } finally {
                pool.shutdownNow();
            }
            var read = new org.springframework.transaction.support.TransactionTemplate(transactionManager);
            read.setReadOnly(true);
            List<LocalDate> dates = read.execute(status -> flightRepository.findBySchedule_IdInAndScheduleDateBetween(
                    List.of(schedule.getId()), LocalDate.now().minusDays(2), LocalDate.now().plusDays(400)).stream().map(Flight::getScheduleDate).toList());
            assertTrue(dates.size() >= 120, "the whole horizon is generated");
            assertEquals(dates.size(), dates.stream().distinct().count(), "one flight per date");
        }
    }

    @Test
    void startupGenerationRunsAsynchronously() throws Exception {
        assertNotNull(FlightScheduleGenerationService.class.getMethod("generateOnStartup").getAnnotation(Async.class),
                "startup generation must not block the main thread");
        assertNotNull(BackendApplication.class.getAnnotation(EnableAsync.class));
    }

    @Test
    void generationScalesLinearly() {
        Airline airline = airline(); Aircraft aircraft = aircraft(airline);
        List<FlightSchedule> schedules = new ArrayList<>();
        for (int i = 0; i < 12; i++) schedules.add(schedule(airline, aircraft, "PERF" + i));
        realisticCatalog(); // like the seed: 11 priced add-ons and 5 shared descriptive services

        org.hibernate.stat.Statistics stats = entityManagerFactory.unwrap(org.hibernate.SessionFactory.class).getStatistics();
        stats.setStatisticsEnabled(true);
        stats.clear();
        long start = System.nanoTime();
        generator.generateUpcoming();
        Duration elapsed = Duration.ofNanos(System.nanoTime() - start);
        long flushes = stats.getFlushCount(), statements = stats.getPrepareStatementCount();

        long flights = schedules.stream().mapToLong(s -> flightRepository.countBySchedule_Id(s.getId())).sum();
        System.out.printf("C-03 generation: %d flights in %d ms, %d flushes, %d SQL statements (%.1f per flight)%n",
                flights, elapsed.toMillis(), flushes, statements, statements / (double) Math.max(1, flights));
        assertTrue(flights >= 12 * 120, "every schedule must be materialized over the horizon");
        // The quadratic cost came from an auto-flush of the whole, ever-growing session before every lookup query.
        // Linear behaviour: no per-flight lookups (at most one flush per schedule batch) and a bounded statement count.
        assertTrue(flushes <= 4L * schedules.size(), "flushes: " + flushes);
        assertTrue(statements <= 25L * flights, "SQL statements per flight: " + statements / (double) flights);
        assertTrue(elapsed.compareTo(Duration.ofSeconds(45)) < 0, "generation took " + elapsed.toSeconds() + " s");
        stats.setStatisticsEnabled(false);
    }

    private void realisticCatalog() {
        String run = UUID.randomUUID().toString().substring(0, 8);
        for (int i = 0; i < 11; i++) {
            Addon addon = new Addon(); addon.setName("Generator add-on " + i + " " + run); addon.setDescription("C-03 catalog");
            addon.setAddonType(i < 3 ? AddonType.BAGGAGE : AddonType.SERVICE); addon.setPrice(new BigDecimal("10.00")); addon.setCurrency("EUR");
            addonRepository.save(addon);
        }
        for (int i = 0; i < 5; i++) {
            com.flightplatform.backend.entity.Service service = new com.flightplatform.backend.entity.Service();
            service.setName("Generator service " + i + " " + run); service.setDescription("C-03 catalog");
            serviceRepository.save(service);
        }
    }

    // ---------- fixtures
    private FlightSchedule schedule(Airline airline, Aircraft aircraft, String label) {
        FlightSchedule s = new FlightSchedule();
        s.setAirline(airline); s.setAircraft(aircraft);
        s.setOriginAirport(airport()); s.setDestinationAirport(airport());
        s.setFlightNumber("GN" + CODES.incrementAndGet());
        s.setDepartureTime(LocalTime.of(9, 0)); s.setFirstLegDurationMinutes(90);
        s.setLayoverMinutes(0); s.setSecondLegDurationMinutes(0);
        s.setRecurrenceType(ScheduleRecurrenceType.DAILY);
        s.setEffectiveStartDate(LocalDate.now()); s.setActive(true);
        s.setBaseFarePrice(new BigDecimal("80.00")); s.setCurrency("EUR"); s.setPriceVariationPercent(new BigDecimal("20.00"));
        s.setScheduleKey("GEN-" + label + "-" + UUID.randomUUID().toString().substring(0, 8));
        s = scheduleRepository.save(s);
        createdSchedules.add(s.getId());
        return s;
    }

    private void blockFareSeedKey(Airline airline, Aircraft aircraft, String seedKey) {
        FlightSegment segment = new FlightSegment(); segment.setSequenceNumber(1); segment.setAirline(airline); segment.setAircraft(aircraft);
        segment.setOriginAirport(airport()); segment.setDestinationAirport(airport()); segment.setFlightNumber("BK" + (100 + CODES.incrementAndGet() % 9000));
        segment.setDepartureTime(LocalDate.now().plusDays(50).atTime(8, 0)); segment.setArrivalTime(LocalDate.now().plusDays(50).atTime(10, 0));
        Flight flight = new Flight(); flight.setSegments(List.of(segment)); flight.setStatus(FlightStatus.SCHEDULED);
        flight = flightService.create(flight);
        FlightFare fare = new FlightFare(); fare.setFareName("Blocker"); fare.setPrice(new BigDecimal("10.00")); fare.setCurrency("EUR");
        fare.setPersonalItemIncluded(true); fare.setCabinBagIncluded(false); fare.setCheckedBagsIncluded(0);
        fare.setChangesAllowed(false); fare.setRefundAllowed(false);
        fare = fareService.create(flight.getId(), fare);
        fare.setSeedKey(seedKey);
        fareRepository.save(fare);
    }

    private Airline airline() {
        String sfx = UUID.randomUUID().toString().replace("-", "").substring(0, 7).toUpperCase();
        Airline a = new Airline(); a.setName("Generator " + sfx); a.setCode("G" + sfx); a.setCountry("Romania");
        return airlineRepository.save(a);
    }

    private Aircraft aircraft(Airline airline) {
        Aircraft a = new Aircraft(); a.setAirline(airline); a.setModel("Generator aircraft");
        a.setRegistrationNumber("G" + UUID.randomUUID().toString().replace("-", "").substring(0, 9).toUpperCase()); a.setTotalSeats(4);
        a = aircraftRepository.save(a);
        for (int i = 1; i <= 4; i++) {
            AircraftSeat seat = new AircraftSeat(); seat.setAircraft(a); seat.setSeatNumber("G" + i); seat.setCabinClass(CabinClass.ECONOMY);
            aircraftSeatRepository.save(seat);
        }
        return a;
    }

    private Airport airport() {
        StringBuilder code;
        do { // other test classes commit airports with random codes; never reuse one
            int value = CODES.getAndIncrement();
            code = new StringBuilder(3);
        for (int i = 0; i < 3; i++) { code.append((char) ('A' + value % 26)); value /= 26; }
        } while (airportRepository.existsByIataCodeIgnoreCase(code.toString()));
        Airport a = new Airport(); a.setName("Generator " + code); a.setIataCode(code.toString());
        a.setCity("City " + code); a.setCountry("Romania"); a.setTimezone("Europe/Bucharest");
        return airportRepository.save(a);
    }
}
