package com.flightplatform.backend.repository;

import com.flightplatform.backend.entity.Aircraft;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import jakarta.persistence.LockModeType;
import java.util.List;
import java.util.Optional;

public interface AircraftRepository extends JpaRepository<Aircraft, Long> {
    boolean existsByAirline_Id(Long airlineId);
    List<Aircraft> findByAirline_Id(Long airlineId);
    Optional<Aircraft> findByRegistrationNumber(String registrationNumber);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select aircraft from Aircraft aircraft where aircraft.id = :id")
    Optional<Aircraft> findByIdForUpdate(Long id);
}
