package com.flightplatform.backend.repository;

import com.flightplatform.backend.entity.FlightFare;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.EntityGraph;
import java.util.List;
import java.util.Collection;

public interface FlightFareRepository extends JpaRepository<FlightFare, Long> {
    boolean existsByFlight_IdAndBaseTicketTrue(Long flightId);
    @EntityGraph(attributePaths = {"flight"})
    List<FlightFare> findByBaseTicketTrue();
    List<FlightFare> findByFlight_Id(Long flightId);
    List<FlightFare> findByFlight_IdIn(Collection<Long> flightIds);
    List<FlightFare> findByFlight_IdInAndBaseTicketTrue(Collection<Long> flightIds);
    boolean existsByFlight_Id(Long flightId);
}
