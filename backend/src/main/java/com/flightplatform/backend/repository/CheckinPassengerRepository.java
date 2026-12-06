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

public interface CheckinPassengerRepository extends JpaRepository<CheckinPassenger, Long> {
    List<CheckinPassenger> findByCheckin_Id(Long checkinId);
    Optional<CheckinPassenger> findByCheckin_IdAndPassenger_Id(Long checkinId, Long passengerId);
}
