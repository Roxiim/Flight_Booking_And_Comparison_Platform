package com.flightplatform.backend.repository;

import com.flightplatform.backend.entity.FlightService;
import com.flightplatform.backend.entity.FlightServiceId;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import java.util.Collection;
import org.springframework.data.jpa.repository.EntityGraph;

public interface FlightServiceRepository extends JpaRepository<FlightService, FlightServiceId> {
    @org.springframework.data.jpa.repository.Modifying(clearAutomatically = true, flushAutomatically = true)
    @org.springframework.data.jpa.repository.Query("delete from FlightService a where a.service.id = :serviceId")
    int deleteAllForService(@org.springframework.data.repository.query.Param("serviceId") Long serviceId);

    @org.springframework.data.jpa.repository.Modifying(clearAutomatically = true, flushAutomatically = true)
    @org.springframework.data.jpa.repository.Query("delete from FlightService a where a.flight.id = :flightId")
    int deleteAllForFlight(@org.springframework.data.repository.query.Param("flightId") Long flightId);

    List<FlightService> findByFlight_Id(Long flightId);
    @EntityGraph(attributePaths = "service")
    List<FlightService> findByFlight_IdIn(Collection<Long> flightIds);
    boolean existsByFlight_IdAndService_Id(Long flightId, Long serviceId);
    boolean existsByFlight_Id(Long flightId);
    boolean existsByService_Id(Long serviceId);

    @org.springframework.data.jpa.repository.Modifying
    @org.springframework.data.jpa.repository.Query("delete from FlightService a where a.flight.id in :flightIds")
    int deleteAllForFlights(@org.springframework.data.repository.query.Param("flightIds") java.util.Collection<Long> flightIds);
}
