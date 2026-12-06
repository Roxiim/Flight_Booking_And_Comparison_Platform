package com.flightplatform.backend.repository;

import com.flightplatform.backend.entity.FlightAddonPrice;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import java.util.Optional;

public interface FlightAddonPriceRepository extends JpaRepository<FlightAddonPrice, Long> {
    @org.springframework.data.jpa.repository.Modifying(clearAutomatically = true, flushAutomatically = true)
    @org.springframework.data.jpa.repository.Query("delete from FlightAddonPrice p where p.addon.id = :addonId")
    int deleteAllForAddon(@org.springframework.data.repository.query.Param("addonId") Long addonId);

    @org.springframework.data.jpa.repository.Modifying(clearAutomatically = true, flushAutomatically = true)
    @org.springframework.data.jpa.repository.Query("delete from FlightAddonPrice p where p.flight.id = :flightId")
    int deleteAllForFlight(@org.springframework.data.repository.query.Param("flightId") Long flightId);

    @EntityGraph(attributePaths = {"addon"})
    List<FlightAddonPrice> findByFlight_Id(Long flightId);
    @EntityGraph(attributePaths = {"addon", "flight"})
    List<FlightAddonPrice> findByFlight_Airline_Id(Long airlineId);
    Optional<FlightAddonPrice> findByFlight_IdAndAddon_Id(Long flightId, Long addonId);
    boolean existsByFlight_IdAndAddon_Id(Long flightId, Long addonId);
    void deleteByFlight_IdAndAddon_Id(Long flightId, Long addonId);

    @org.springframework.data.jpa.repository.Query("select count(p) from FlightAddonPrice p where p.flight.airline.id = :airlineId")
    long countForAirline(@org.springframework.data.repository.query.Param("airlineId") Long airlineId);

    @org.springframework.data.jpa.repository.Query("select count(p) from FlightAddonPrice p where p.flight.airline.id = :airlineId and p.addon.addonType = com.flightplatform.backend.entity.AddonType.BAGGAGE")
    long countBaggageForAirline(@org.springframework.data.repository.query.Param("airlineId") Long airlineId);

    @org.springframework.data.jpa.repository.Modifying
    @org.springframework.data.jpa.repository.Query("delete from FlightAddonPrice p where p.flight.id in :flightIds")
    int deleteAllForFlights(@org.springframework.data.repository.query.Param("flightIds") java.util.Collection<Long> flightIds);
}
