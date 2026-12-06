package com.flightplatform.backend.repository;

import com.flightplatform.backend.entity.*;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface CheckinRepository extends JpaRepository<Checkin, Long> {
    Optional<Checkin> findByBookingFlight_Id(Long bookingFlightId);
    List<Checkin> findByBooking_Id(Long bookingId);
    List<Checkin> findByBookingFlight_IdIn(java.util.Collection<Long> bookingFlightIds);
    boolean existsByBooking_IdAndStatus(Long bookingId, CheckinStatus status);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select c from Checkin c where c.id = :id")
    Optional<Checkin> findByIdForUpdate(@Param("id") Long id);

    /** Sessions left open past their inactivity deadline (cleanup job). */
    @Query("select c.id from Checkin c where c.status = com.flightplatform.backend.entity.CheckinStatus.IN_PROGRESS and c.expiresAt <= :now")
    List<Long> findExpiredInProgressIds(@Param("now") LocalDateTime now);
}
