package com.flightplatform.backend.repository;

import com.flightplatform.backend.entity.BookingFlight;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import java.time.LocalDateTime;

public interface BookingFlightRepository extends JpaRepository<BookingFlight, Long> {
    List<BookingFlight> findByBooking_Id(Long bookingId);

    /** Check-in summaries: the directions of many bookings with their itinerary, in one query. */
    @Query("select bf from BookingFlight bf join fetch bf.flight where bf.booking.id in :bookingIds")
    List<BookingFlight> findWithFlightByBookingIds(@Param("bookingIds") java.util.Collection<Long> bookingIds);
    long countByBooking_Id(Long bookingId);
    boolean existsByFlight_Id(Long flightId);

    @Query("select distinct bf.booking.id from BookingFlight bf where bf.flight.id = :flightId")
    List<Long> findBookingIdsByFlightId(@Param("flightId") Long flightId);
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

    /** A-17: which flights of a page already have bookings (only the price can change on those). */
    @Query("select distinct bf.flight.id from BookingFlight bf where bf.flight.id in :flightIds")
    List<Long> findBookedFlightIds(@Param("flightIds") java.util.Collection<Long> flightIds);

    /** M-3: booking status per flight; expired holds do not protect a generated flight from a schedule change. */
    @Query("select bf.flight.id, bf.booking.status from BookingFlight bf where bf.flight.id in :flightIds")
    List<Object[]> findBookingStatusesForFlights(@Param("flightIds") java.util.Collection<Long> flightIds);
}
