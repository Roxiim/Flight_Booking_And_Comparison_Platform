package com.flightplatform.backend.repository;

import com.flightplatform.backend.entity.FlightAddonPrice;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import java.util.Optional;

public interface FlightAddonPriceRepository extends JpaRepository<FlightAddonPrice, Long> {
    @EntityGraph(attributePaths = {"addon"})
    List<FlightAddonPrice> findByFlight_Id(Long flightId);
    @EntityGraph(attributePaths = {"addon", "flight"})
    List<FlightAddonPrice> findByFlight_Airline_Id(Long airlineId);
    Optional<FlightAddonPrice> findByFlight_IdAndAddon_Id(Long flightId, Long addonId);
    boolean existsByFlight_IdAndAddon_Id(Long flightId, Long addonId);
    void deleteByFlight_IdAndAddon_Id(Long flightId, Long addonId);
}
