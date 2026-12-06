package com.flightplatform.backend.service;

import com.flightplatform.backend.entity.*;
import com.flightplatform.backend.repository.*;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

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
 * Audit 02 / P-02, P-03: a new global add-on or service is provisioned to the future flights in batches
 * (no per-flight lookups, bounded persistence context), never to past flights. Not @Transactional: the services
 * manage their own transaction and the test checks what was committed.
 */
@SpringBootTest
class CatalogProvisioningIntegrationTest {
    private static final AtomicInteger CODES = new AtomicInteger(18_000);

    @Autowired FlightScheduleGenerationService generator;
    @Autowired FlightScheduleRepository scheduleRepository;
    @Autowired FlightRepository flightRepository;
    @Autowired FlightSegmentRepository flightSegmentRepository;
    @Autowired FlightAddonPriceRepository addonPriceRepository;
    @Autowired FlightServiceRepository flightServiceRepository;
    @Autowired AddonService addonService;
    @Autowired ServiceService serviceService;
    @Autowired AirlineRepository airlineRepository;
    @Autowired AircraftRepository aircraftRepository;
    @Autowired AircraftSeatRepository aircraftSeatRepository;
    @Autowired AirportRepository airportRepository;
    @Autowired jakarta.persistence.EntityManagerFactory entityManagerFactory;

    private final List<Long> createdSchedules = new ArrayList<>();

    @AfterEach
    void deactivateTestSchedules() {
        for (Long id : createdSchedules) scheduleRepository.findById(id).ifPresent(s -> { s.setActive(false); scheduleRepository.save(s); });
    }

    @Test
    void newGlobalAddonIsProvisionedToFutureFlightsInBatches() {
        Fleet fleet = fleet();
        org.hibernate.stat.Statistics stats = statistics();

        long start = System.nanoTime();
        Addon addon = new Addon(); addon.setName("Provisioned add-on " + UUID.randomUUID()); addon.setPrice(new BigDecimal("30.00")); addon.setCurrency("EUR");
        Addon saved = addonService.create(addon);
        Duration elapsed = Duration.ofNanos(System.nanoTime() - start);
        long flushes = stats.getFlushCount(), statements = stats.getPrepareStatementCount();
        stats.setStatisticsEnabled(false);

        long offered = fleet.futureFlightIds.stream().filter(id -> addonPriceRepository.findByFlight_IdAndAddon_Id(id, saved.getId()).isPresent()).count();
        System.out.printf("P-02 add-on provisioning: %d future flights in %d ms, %d flushes, %d SQL statements%n",
                fleet.futureFlightIds.size(), elapsed.toMillis(), flushes, statements);
        assertEquals(fleet.futureFlightIds.size(), offered, "every future flight of the test fleet gets the new add-on");
        assertTrue(addonPriceRepository.findByFlight_IdAndAddon_Id(fleet.pastFlightId, saved.getId()).isEmpty(), "past flights are not provisioned");
        assertLinear(flushes, statements, fleet.futureFlightIds.size(), elapsed);
    }

    @Test
    void newGlobalServiceIsAttachedToFutureFlightsInBatches() {
        Fleet fleet = fleet();
        org.hibernate.stat.Statistics stats = statistics();

        long start = System.nanoTime();
        com.flightplatform.backend.entity.Service service = new com.flightplatform.backend.entity.Service();
        service.setName("Provisioned service " + UUID.randomUUID());
        com.flightplatform.backend.entity.Service saved = serviceService.create(service);
        Duration elapsed = Duration.ofNanos(System.nanoTime() - start);
        long flushes = stats.getFlushCount(), statements = stats.getPrepareStatementCount();
        stats.setStatisticsEnabled(false);

        long attached = fleet.futureFlightIds.stream().filter(id -> flightServiceRepository.existsByFlight_IdAndService_Id(id, saved.getId())).count();
        System.out.printf("P-03 service provisioning: %d future flights in %d ms, %d flushes, %d SQL statements%n",
                fleet.futureFlightIds.size(), elapsed.toMillis(), flushes, statements);
        assertEquals(fleet.futureFlightIds.size(), attached, "every future flight of the test fleet gets the new service");
        assertFalse(flightServiceRepository.existsByFlight_IdAndService_Id(fleet.pastFlightId, saved.getId()), "past flights are not touched");
        assertLinear(flushes, statements, fleet.futureFlightIds.size(), elapsed);
    }

    private static void assertLinear(long flushes, long statements, int flights, Duration elapsed) {
        // Linear: inserts in batches, no lookup (and therefore no auto-flush) per flight.
        assertTrue(flushes <= flights / 100 + 10, "flushes: " + flushes);
        assertTrue(statements <= 2L * flights + 50, "SQL statements: " + statements + " for " + flights + " flights");
        assertTrue(elapsed.compareTo(Duration.ofSeconds(30)) < 0, "took " + elapsed.toSeconds() + " s");
    }

    private org.hibernate.stat.Statistics statistics() {
        org.hibernate.stat.Statistics stats = entityManagerFactory.unwrap(org.hibernate.SessionFactory.class).getStatistics();
        stats.setStatisticsEnabled(true);
        stats.clear();
        return stats;
    }

    // ---------- fixtures: 12 daily schedules (~1450 flights) + one flight moved into the past
    private record Fleet(List<Long> futureFlightIds, Long pastFlightId) { }

    private Fleet fleet() {
        Airline airline = new Airline(); String sfx = UUID.randomUUID().toString().replace("-", "").substring(0, 7).toUpperCase();
        airline.setName("Catalog " + sfx); airline.setCode("C" + sfx); airline.setCountry("Romania"); airline = airlineRepository.save(airline);
        Aircraft aircraft = new Aircraft(); aircraft.setAirline(airline); aircraft.setModel("Catalog aircraft");
        aircraft.setRegistrationNumber("C" + UUID.randomUUID().toString().replace("-", "").substring(0, 9).toUpperCase()); aircraft.setTotalSeats(2);
        aircraft = aircraftRepository.save(aircraft);
        for (int i = 1; i <= 2; i++) { AircraftSeat seat = new AircraftSeat(); seat.setAircraft(aircraft); seat.setSeatNumber("C" + i); seat.setCabinClass(CabinClass.ECONOMY); aircraftSeatRepository.save(seat); }
        List<Long> scheduleIds = new ArrayList<>();
        for (int i = 0; i < 12; i++) {
            FlightSchedule s = new FlightSchedule(); s.setAirline(airline); s.setAircraft(aircraft);
            s.setOriginAirport(airport()); s.setDestinationAirport(airport()); s.setFlightNumber("CT" + CODES.incrementAndGet());
            s.setDepartureTime(LocalTime.of(9, 0)); s.setFirstLegDurationMinutes(90); s.setLayoverMinutes(0); s.setSecondLegDurationMinutes(0);
            s.setRecurrenceType(ScheduleRecurrenceType.DAILY); s.setEffectiveStartDate(LocalDate.now()); s.setActive(true);
            s.setBaseFarePrice(new BigDecimal("80.00")); s.setCurrency("EUR"); s.setPriceVariationPercent(new BigDecimal("20.00"));
            s.setScheduleKey("CAT-" + UUID.randomUUID().toString().substring(0, 12));
            s = scheduleRepository.save(s); scheduleIds.add(s.getId()); createdSchedules.add(s.getId());
        }
        generator.generateUpcoming();
        List<Long> flightIds = new ArrayList<>();
        for (Long scheduleId : scheduleIds) {
            flightRepository.findBySchedule_IdInAndScheduleDateBetween(List.of(scheduleId), LocalDate.now().minusDays(2), LocalDate.now().plusDays(400))
                    .stream().filter(f -> f.getDepartureTime().isAfter(java.time.LocalDateTime.now())) // today's 09:00 legs may have left already
                    .forEach(f -> flightIds.add(f.getId()));
        }
        // Move one flight into the past (both the itinerary and its leg).
        Long pastId = flightIds.removeLast();
        Flight past = flightRepository.findById(pastId).orElseThrow();
        java.time.LocalDateTime then = java.time.LocalDateTime.now().minusDays(3);
        past.setDepartureTime(then); past.setArrivalTime(then.plusHours(2)); flightRepository.save(past);
        flightSegmentRepository.findByFlight_IdOrderBySequenceNumberAsc(pastId).forEach(seg -> { seg.setDepartureTime(then); seg.setArrivalTime(then.plusHours(2)); flightSegmentRepository.save(seg); });
        return new Fleet(flightIds, pastId);
    }

    private Airport airport() {
        StringBuilder code;
        do {
            int value = CODES.getAndIncrement();
            code = new StringBuilder(3);
            for (int i = 0; i < 3; i++) { code.append((char) ('A' + value % 26)); value /= 26; }
        } while (airportRepository.existsByIataCodeIgnoreCase(code.toString()));
        Airport a = new Airport(); a.setName("Catalog " + code); a.setIataCode(code.toString()); a.setCity("City " + code); a.setCountry("Romania"); a.setTimezone("Europe/Bucharest");
        return airportRepository.save(a);
    }
}
