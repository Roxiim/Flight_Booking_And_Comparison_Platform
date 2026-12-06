package com.flightplatform.backend.repository;

import com.flightplatform.backend.entity.FlightFare;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.EntityGraph;
import java.util.List;
import java.util.Collection;

public interface FlightFareRepository extends JpaRepository<FlightFare, Long> {
    @org.springframework.data.jpa.repository.Modifying(clearAutomatically = true, flushAutomatically = true)
    @org.springframework.data.jpa.repository.Query("delete from FlightFare f where f.flight.id = :flightId")
    int deleteAllForFlight(@org.springframework.data.repository.query.Param("flightId") Long flightId);

    boolean existsByFlight_IdAndBaseTicketTrue(Long flightId);
    @EntityGraph(attributePaths = {"flight"})
    List<FlightFare> findByBaseTicketTrue();
    List<FlightFare> findByFlight_Id(Long flightId);
    List<FlightFare> findByFlight_IdIn(Collection<Long> flightIds);
    List<FlightFare> findByFlight_IdInAndBaseTicketTrue(Collection<Long> flightIds);
    boolean existsByFlight_Id(Long flightId);

    @org.springframework.data.jpa.repository.Query("select count(f) from FlightFare f where f.flight.airline.id = :airlineId")
    long countForAirline(@org.springframework.data.repository.query.Param("airlineId") Long airlineId);

    @org.springframework.data.jpa.repository.Query("select count(distinct f.flight.id) from FlightFare f where f.flight.airline.id = :airlineId and f.baseTicket = true")
    long countFlightsWithBaseFareForAirline(@org.springframework.data.repository.query.Param("airlineId") Long airlineId);

    @org.springframework.data.jpa.repository.Modifying
    @org.springframework.data.jpa.repository.Query("delete from FlightFare f where f.flight.id in :flightIds")
    int deleteAllForFlights(@org.springframework.data.repository.query.Param("flightIds") java.util.Collection<Long> flightIds);
}
