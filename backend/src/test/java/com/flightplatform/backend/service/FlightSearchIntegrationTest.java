package com.flightplatform.backend.service;

import com.flightplatform.backend.entity.*;
import com.flightplatform.backend.repository.AircraftRepository;
import com.flightplatform.backend.repository.AircraftSeatRepository;
import com.flightplatform.backend.repository.AirlineRepository;
import com.flightplatform.backend.repository.AirportRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.transaction.annotation.Transactional;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@Transactional
class FlightSearchIntegrationTest {
    @Autowired AirlineRepository airlineRepository;
    @Autowired AircraftRepository aircraftRepository;
    @Autowired AircraftSeatRepository aircraftSeatRepository;
    @Autowired AirportRepository airportRepository;
    @Autowired FlightService flightService;
    @Autowired FlightFareService fareService;

    @Test void filtersByRouteDateFareAndCabinWithoutDuplicateFlights() {
        Airline airline = new Airline(); airline.setName("Integration Air"); airline.setCode("IA"); airline.setCountry("RO");
        airline = airlineRepository.save(airline);
        Aircraft aircraft = new Aircraft(); aircraft.setAirline(airline); aircraft.setModel("A320");
        aircraft.setRegistrationNumber("YR-INT-01"); aircraft.setTotalSeats(2);
        aircraft = aircraftRepository.save(aircraft);
        AircraftSeat seat = new AircraftSeat(); seat.setAircraft(aircraft); seat.setSeatNumber("1A"); seat.setCabinClass(CabinClass.ECONOMY);
        aircraftSeatRepository.save(seat);
        Airport origin = airport("Origin Airport", "AAA");
        Airport destination = airport("Destination Airport", "BBB");
        LocalDate date = LocalDate.now().plusDays(3);
        Flight flight = new Flight(); flight.setAirline(airline); flight.setAircraft(aircraft); flight.setOriginAirport(origin);
        flight.setDestinationAirport(destination); flight.setFlightNumber("IA100"); flight.setDepartureTime(date.atTime(8, 0));
        flight.setArrivalTime(date.atTime(10, 0)); flight.setStatus(FlightStatus.SCHEDULED);
        flight = flightService.create(flight);
        fareService.create(flight.getId(), fare("Base ticket", "55.00"));

        Page<Flight> results = flightService.searchFlights("AAA", "BBB", date, airline.getId(),
                date.atTime(7, 0), date.atTime(9, 0), date.atTime(9, 0), date.atTime(11, 0),
                new BigDecimal("50.00"), new BigDecimal("80.00"), 0, CabinClass.ECONOMY, PageRequest.of(0, 10));

        assertEquals(1, results.getTotalElements());
        assertEquals("IA100", results.getContent().getFirst().getFlightNumber());
        assertEquals(1, results.getContent().getFirst().getSegments().size());
        assertEquals(0, results.getContent().getFirst().getNumberOfStops());
    }

    @Test void searchesAndMapsOrderedConnectingItineraryAcrossCarriersAndAircraft() {
        Airline firstCarrier = new Airline(); firstCarrier.setName("First Leg Air"); firstCarrier.setCode("F1"); firstCarrier.setCountry("RO");
        firstCarrier = airlineRepository.save(firstCarrier);
        Airline secondCarrier = new Airline(); secondCarrier.setName("Second Leg Air"); secondCarrier.setCode("S2"); secondCarrier.setCountry("DE");
        secondCarrier = airlineRepository.save(secondCarrier);
        Aircraft firstAircraft = aircraft(firstCarrier, "YR-CNX-1");
        Aircraft secondAircraft = aircraft(secondCarrier, "DE-CNX-2");
        Airport origin = airport("Connecting Origin", "CGA");
        Airport middle = airport("Connecting Hub", "CGH");
        Airport destination = airport("Connecting Destination", "CGD");
        LocalDate travelDate = LocalDate.now().plusDays(5);
        LocalDateTime firstDeparture = travelDate.atTime(8, 0);
        LocalDateTime firstArrival = travelDate.atTime(10, 0);
        LocalDateTime secondDeparture = travelDate.atTime(11, 30);
        LocalDateTime finalArrival = travelDate.atTime(13, 0);

        Flight flight = new Flight();
        flight.setSegments(List.of(segment(1, firstCarrier, firstAircraft, origin, middle, "F1100", firstDeparture, firstArrival),
                segment(2, secondCarrier, secondAircraft, middle, destination, "S2200", secondDeparture, finalArrival)));
        flight.setStatus(FlightStatus.SCHEDULED);
        flight = flightService.create(flight);
        fareService.create(flight.getId(), fare("Connect Flex", "210.00"));

        Page<Flight> results = flightService.searchFlights("CGA", "CGD", travelDate, firstCarrier.getId(),
                null, null, null, null, new BigDecimal("200.00"), new BigDecimal("220.00"),
                1, null, PageRequest.of(0, 10));

        assertEquals(1, results.getTotalElements());
        Flight found = results.getContent().getFirst();
        assertTrue(found.isItineraryComplete());
        assertEquals(1, found.getNumberOfStops());
        assertEquals("CGA", found.getOriginAirport().getIataCode());
        assertEquals("CGD", found.getDestinationAirport().getIataCode());
        assertEquals(List.of(1, 2), found.getSegments().stream().map(FlightSegment::getSequenceNumber).toList());
        assertEquals(90, java.time.Duration.between(found.getSegments().get(0).getArrivalTime(),
                found.getSegments().get(1).getDepartureTime()).toMinutes());
        assertNotEquals(found.getSegments().get(0).getAircraft().getId(), found.getSegments().get(1).getAircraft().getId());
        assertEquals(300, java.time.Duration.between(found.getDepartureTime(), found.getArrivalTime()).toMinutes());
    }

    private Airport airport(String name, String code) {
        Airport airport = new Airport(); airport.setName(name); airport.setIataCode(code); airport.setCity("Test City"); airport.setCountry("Romania");
        return airportRepository.save(airport);
    }

    private Aircraft aircraft(Airline airline, String registration) {
        Aircraft aircraft = new Aircraft(); aircraft.setAirline(airline); aircraft.setModel("A320");
        aircraft.setRegistrationNumber(registration); aircraft.setTotalSeats(2);
        aircraft = aircraftRepository.save(aircraft);
        AircraftSeat seat = new AircraftSeat(); seat.setAircraft(aircraft); seat.setSeatNumber("1A"); seat.setCabinClass(CabinClass.ECONOMY);
        aircraftSeatRepository.save(seat);
        return aircraft;
    }

    private static FlightSegment segment(int order, Airline airline, Aircraft aircraft, Airport origin, Airport destination,
                                         String number, LocalDateTime departure, LocalDateTime arrival) {
        FlightSegment segment = new FlightSegment(); segment.setSequenceNumber(order); segment.setAirline(airline);
        segment.setAircraft(aircraft); segment.setOriginAirport(origin); segment.setDestinationAirport(destination);
        segment.setFlightNumber(number); segment.setDepartureTime(departure); segment.setArrivalTime(arrival);
        return segment;
    }

    private static FlightFare fare(String name, String price) {
        FlightFare fare = new FlightFare(); fare.setFareName(name); fare.setPrice(new BigDecimal(price)); fare.setCurrency("EUR"); return fare;
    }
}
