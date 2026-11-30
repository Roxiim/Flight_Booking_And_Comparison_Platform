package com.flightplatform.backend.repository;

import com.flightplatform.backend.entity.BookingFlight;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import java.time.LocalDateTime;

public interface BookingFlightRepository extends JpaRepository<BookingFlight, Long> {
    List<BookingFlight> findByBooking_Id(Long bookingId);
    long countByBooking_Id(Long bookingId);
    boolean existsByFlight_Id(Long flightId);
    boolean existsByFare_Id(Long fareId);

    @Query("""
            select count(distinct bf.booking.id) from BookingFlight bf
            where exists (select segment.id from FlightSegment segment
                          where segment.flight = bf.flight and segment.airline.id = :airlineId)
            """)
    long countDistinctBookingsForAirline(@Param("airlineId") Long airlineId);

    @Query("select distinct bf.booking.id from BookingFlight bf where bf.flight.id = :flightId "
            + "and bf.booking.status = com.flightplatform.backend.entity.BookingStatus.PENDING "
            + "and bf.booking.expiresAt is not null and bf.booking.expiresAt <= :now")
    List<Long> findExpiredPendingBookingIdsForFlight(@Param("flightId") Long flightId, @Param("now") LocalDateTime now);
}
