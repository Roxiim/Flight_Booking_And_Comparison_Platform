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

public interface BoardingPassRepository extends JpaRepository<BoardingPass, Long> {
    List<BoardingPass> findByCheckin_IdOrderByFlightSegment_SequenceNumberAscPassenger_IdAsc(Long checkinId);
    List<BoardingPass> findByCheckin_Booking_Id(Long bookingId);

    /** Highest boarding sequence already used on a segment; callers hold the flight lock. */
    @Query("select coalesce(max(bp.sequenceNumber), 0) from BoardingPass bp where bp.flightSegment.id = :segmentId")
    int maxSequence(@Param("segmentId") Long segmentId);
}
