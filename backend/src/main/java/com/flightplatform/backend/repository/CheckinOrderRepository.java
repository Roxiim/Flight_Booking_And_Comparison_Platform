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

public interface CheckinOrderRepository extends JpaRepository<CheckinOrder, Long> {
    Optional<CheckinOrder> findFirstByCheckin_IdAndStatus(Long checkinId, CheckinOrderStatus status);
    List<CheckinOrder> findByCheckin_IdOrderByIdDesc(Long checkinId);
    List<CheckinOrder> findByCheckin_Booking_Id(Long bookingId);

    /** Draft carts whose seat holds have expired (cleanup job). */
    @Query("select o.id from CheckinOrder o where o.status = com.flightplatform.backend.entity.CheckinOrderStatus.DRAFT "
            + "and o.holdsExpireAt is not null and o.holdsExpireAt <= :now")
    List<Long> findExpiredDraftIds(@Param("now") LocalDateTime now);
}
