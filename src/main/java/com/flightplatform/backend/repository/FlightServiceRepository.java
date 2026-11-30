package com.flightplatform.backend.repository;

import com.flightplatform.backend.entity.FlightService;
import com.flightplatform.backend.entity.FlightServiceId;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import java.util.Collection;
import org.springframework.data.jpa.repository.EntityGraph;

public interface FlightServiceRepository extends JpaRepository<FlightService, FlightServiceId> {
    List<FlightService> findByFlight_Id(Long flightId);
    @EntityGraph(attributePaths = "service")
    List<FlightService> findByFlight_IdIn(Collection<Long> flightIds);
    boolean existsByFlight_IdAndService_Id(Long flightId, Long serviceId);
    boolean existsByFlight_Id(Long flightId);
    boolean existsByService_Id(Long serviceId);

}
