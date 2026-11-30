package com.flightplatform.backend.repository;

import com.flightplatform.backend.entity.Service;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.Optional;
import java.util.List;
import java.util.Collection;

public interface ServiceRepository extends JpaRepository<Service, Long> {
    Optional<Service> findByName(String name);
    Optional<Service> findByNameIgnoreCase(String name);
    Optional<Service> findByAirlineIsNullAndNameIgnoreCase(String name);
    List<Service> findByAirlineIsNullOrderByNameAsc();
    @org.springframework.data.jpa.repository.EntityGraph(attributePaths = "airline")
    List<Service> findByAirline_IdOrderByNameAsc(Long airlineId);
    @org.springframework.data.jpa.repository.EntityGraph(attributePaths = "airline")
    List<Service> findByAirline_IdInOrderByNameAsc(Collection<Long> airlineIds);
    boolean existsByAirlineIsNullAndNameIgnoreCase(String name);
    boolean existsByAirline_IdAndNameIgnoreCase(Long airlineId, String name);
}
