package com.flightplatform.backend.repository;

import com.flightplatform.backend.entity.FlightSegment;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;

public interface FlightSegmentRepository extends JpaRepository<FlightSegment, Long> {
    List<FlightSegment> findByFlight_IdOrderBySequenceNumberAsc(Long flightId);
    boolean existsByFlight_Id(Long flightId);
    boolean existsByAircraft_Id(Long aircraftId);
    long countByAircraft_Id(Long aircraftId);
    boolean existsByAirline_Id(Long airlineId);
}
