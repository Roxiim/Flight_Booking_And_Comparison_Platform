package com.flightplatform.backend.repository;

import com.flightplatform.backend.entity.FlightSchedule;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;

public interface FlightScheduleRepository extends JpaRepository<FlightSchedule, Long> {
    @EntityGraph(attributePaths = {"airline", "aircraft", "aircraft.airline", "originAirport", "destinationAirport",
            "connectionAirport", "connectionAirline", "connectionAircraft", "connectionAircraft.airline", "operatingDays"})
    List<FlightSchedule> findByActiveTrue();
}
