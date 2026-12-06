package com.flightplatform.backend.repository;

import com.flightplatform.backend.entity.FlightSegment;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;

public interface FlightSegmentRepository extends JpaRepository<FlightSegment, Long> {
    List<FlightSegment> findByFlight_IdOrderBySequenceNumberAsc(Long flightId);

    /** Check-in summaries: the legs of many itineraries with their airports, in one query. */
    @org.springframework.data.jpa.repository.Query("select s from FlightSegment s join fetch s.originAirport join fetch s.destinationAirport "
            + "where s.flight.id in :flightIds order by s.flight.id, s.sequenceNumber")
    List<FlightSegment> findWithAirportsByFlightIds(@org.springframework.data.repository.query.Param("flightIds") java.util.Collection<Long> flightIds);
    boolean existsByFlight_Id(Long flightId);
    boolean existsByAircraft_Id(Long aircraftId);
    long countByAircraft_Id(Long aircraftId);
    boolean existsByAirline_Id(Long airlineId);

    @org.springframework.data.jpa.repository.Query("select count(s) > 0 from FlightSegment s where (s.originAirport.id = :airportId or s.destinationAirport.id = :airportId) and s.arrivalTime > :now")
    boolean existsFutureLegAtAirport(@org.springframework.data.repository.query.Param("airportId") Long airportId, @org.springframework.data.repository.query.Param("now") java.time.LocalDateTime now);

    /** A-08: flights per aircraft of one airline, counted in the database. */
    @org.springframework.data.jpa.repository.Query("select s.aircraft.id, count(distinct s.flight.id) from FlightSegment s where s.aircraft.airline.id = :airlineId group by s.aircraft.id")
    List<Object[]> countFlightsPerAircraft(@org.springframework.data.repository.query.Param("airlineId") Long airlineId);

    @org.springframework.data.jpa.repository.Query("select count(distinct s.flight.id) from FlightSegment s where s.aircraft.id = :aircraftId")
    long countFlightsForAircraft(@org.springframework.data.repository.query.Param("aircraftId") Long aircraftId);

    /** A-15: another open flight of the airline already uses this number for a different leg on the same local day. */
    @org.springframework.data.jpa.repository.Query("""
            select count(s) > 0 from FlightSegment s
            where s.airline.id = :airlineId and upper(s.flightNumber) = :flightNumber
              and s.departureTime >= :dayStart and s.departureTime < :dayEnd
              and s.flight.status <> com.flightplatform.backend.entity.FlightStatus.CANCELLED
              and (:flightId is null or s.flight.id <> :flightId)
              and not (s.originAirport.id = :originId and s.destinationAirport.id = :destinationId and s.departureTime = :departure)
            """)
    boolean existsFlightNumberConflict(@org.springframework.data.repository.query.Param("airlineId") Long airlineId, @org.springframework.data.repository.query.Param("flightNumber") String flightNumber,
            @org.springframework.data.repository.query.Param("dayStart") java.time.LocalDateTime dayStart, @org.springframework.data.repository.query.Param("dayEnd") java.time.LocalDateTime dayEnd,
            @org.springframework.data.repository.query.Param("flightId") Long flightId, @org.springframework.data.repository.query.Param("originId") Long originId, @org.springframework.data.repository.query.Param("destinationId") Long destinationId,
            @org.springframework.data.repository.query.Param("departure") java.time.LocalDateTime departure);

    @org.springframework.data.jpa.repository.Modifying
    @org.springframework.data.jpa.repository.Query("delete from FlightSegment s where s.flight.id in :flightIds")
    int deleteAllForFlights(@org.springframework.data.repository.query.Param("flightIds") java.util.Collection<Long> flightIds);
}
