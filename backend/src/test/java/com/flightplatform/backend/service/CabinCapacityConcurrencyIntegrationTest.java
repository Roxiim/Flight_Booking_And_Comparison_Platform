package com.flightplatform.backend.service;

import com.flightplatform.backend.dto.BookingDtos;
import com.flightplatform.backend.dto.PassengerDtos;
import com.flightplatform.backend.entity.*;
import com.flightplatform.backend.repository.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Check-in phase 1: two customers book the last economy place at the same time, both without choosing a seat.
 * The flight lock serialises them and the per-passenger capacity check lets only one through.
 * Not @Transactional: each booking commits on its own thread.
 */
@SpringBootTest
class CabinCapacityConcurrencyIntegrationTest {
    private static final AtomicInteger CODES = new AtomicInteger(15_000);

    @Autowired AirlineRepository airlineRepository;
    @Autowired AircraftRepository aircraftRepository;
    @Autowired AircraftSeatRepository aircraftSeatRepository;
    @Autowired AirportRepository airportRepository;
    @Autowired FlightFareService fareService;
    @Autowired com.flightplatform.backend.service.FlightService flightService;
    @Autowired UserService userService;
    @Autowired BookingService bookingService;
    @Autowired SeatCapacityService seatCapacityService;

    @Test
    void onlyOneOfTwoConcurrentBookingsGetsTheLastPlaceInTheCabin() throws Exception {
        String suffix = UUID.randomUUID().toString().replace("-", "").substring(0, 7).toUpperCase();
        Airline airline = new Airline(); airline.setName("Race airline " + suffix); airline.setCode("C" + suffix); airline.setCountry("Romania");
        airline = airlineRepository.save(airline);
        Aircraft aircraft = new Aircraft(); aircraft.setAirline(airline); aircraft.setModel("Race aircraft");
        aircraft.setRegistrationNumber("C" + suffix + "X"); aircraft.setTotalSeats(1);
        aircraft = aircraftRepository.save(aircraft);
        AircraftSeat only = new AircraftSeat(); only.setAircraft(aircraft); only.setSeatNumber("1A"); only.setCabinClass(CabinClass.ECONOMY);
        aircraftSeatRepository.save(only);
        LocalDate day = LocalDate.now().plusDays(25);
        FlightSegment segment = new FlightSegment(); segment.setSequenceNumber(1); segment.setAirline(airline); segment.setAircraft(aircraft);
        segment.setOriginAirport(airport()); segment.setDestinationAirport(airport()); segment.setFlightNumber("RC" + CODES.incrementAndGet());
        segment.setDepartureTime(day.atTime(9, 0)); segment.setArrivalTime(day.atTime(11, 0));
        Flight flight = new Flight(); flight.setSegments(List.of(segment)); flight.setStatus(FlightStatus.SCHEDULED);
        Flight saved = flightService.create(flight);
        FlightFare fare = new FlightFare(); fare.setFareName("Basic"); fare.setPrice(new BigDecimal("50.00")); fare.setCurrency("EUR");
        fare.setPersonalItemIncluded(true); fare.setCabinBagIncluded(false); fare.setCheckedBagsIncluded(0);
        fare.setChangesAllowed(false); fare.setRefundAllowed(false);
        FlightFare savedFare = fareService.create(saved.getId(), fare);
        Long first = customer(), second = customer();

        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch start = new CountDownLatch(1);
        try {
            List<Future<Boolean>> results = new ArrayList<>();
            for (Long customerId : List.of(first, second)) {
                results.add(pool.submit(() -> {
                    start.await();
                    try {
                        bookingService.createBooking(customerId, new BookingDtos.CreateRequest(
                                List.of(new PassengerDtos.Request("Race", "Tester", LocalDate.now().minusYears(30), null, "RO", "+40712345678")),
                                List.of(new BookingDtos.ItinerarySelection(saved.getId(), savedFare.getId(), List.of(), List.of()))));
                        return true;
                    } catch (RuntimeException refused) {
                        return false; // cabin full, or the lock wait timed out: either way no second place was sold
                    }
                }));
            }
            start.countDown();
            int successes = 0;
            for (Future<Boolean> result : results) if (result.get(30, TimeUnit.SECONDS)) successes++;

            assertEquals(1, successes);
            int passengers = seatCapacityService.snapshot(saved.getSegments()).getOrDefault(saved.getSegments().getFirst().getId(), java.util.Map.of())
                    .values().stream().mapToInt(Integer::intValue).sum();
            assertEquals(1, passengers);
        } finally {
            pool.shutdownNow();
        }
    }

    private Long customer() {
        User u = new User(); u.setFirstName("Race"); u.setLastName("Customer");
        u.setEmail("race-" + UUID.randomUUID() + "@example.com"); u.setPassword("ValidPassword123!"); u.setRole(UserRole.CUSTOMER);
        return userService.create(u).getId();
    }

    private Airport airport() {
        StringBuilder code;
        do {
            int value = CODES.getAndIncrement();
            code = new StringBuilder(3);
            for (int index = 0; index < 3; index++) { code.append((char) ('A' + value % 26)); value /= 26; }
        } while (airportRepository.existsByIataCodeIgnoreCase(code.toString()));
        Airport airport = new Airport(); airport.setName("Race airport " + code); airport.setIataCode(code.toString());
        airport.setCity("City " + code); airport.setCountry("Romania"); airport.setCountryCode("RO"); airport.setTimezone("UTC");
        return airportRepository.save(airport);
    }
}
