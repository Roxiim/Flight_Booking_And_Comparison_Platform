package com.flightplatform.backend.repository;

import com.flightplatform.backend.entity.BookingSeat;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import java.util.Optional;
import java.util.Collection;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import java.time.LocalDateTime;
import com.flightplatform.backend.entity.BookingStatus;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface BookingSeatRepository extends JpaRepository<BookingSeat, Long> {
    interface Occupancy { Long getSegmentId(); com.flightplatform.backend.entity.CabinClass getCabinClass(); long getOccupiedSeats(); }

    @Query("select bs.flightSegment.id as segmentId, bs.aircraftSeat.cabinClass as cabinClass, count(bs.id) as occupiedSeats "
            + "from BookingSeat bs join bs.bookingFlight.booking b "
            + "where bs.flightSegment.id in :segmentIds and b.status not in :inactiveStatuses "
            + "and (b.status <> :pendingStatus or b.expiresAt is null or b.expiresAt > :now) "
            + "and (bs.status = com.flightplatform.backend.entity.BookingSeatStatus.ASSIGNED or bs.heldUntil > :now) group by bs.flightSegment.id, bs.aircraftSeat.cabinClass")
    java.util.List<Occupancy> countActiveSeatsBySegment(@Param("segmentIds") Collection<Long> segmentIds,
            @Param("inactiveStatuses") Collection<BookingStatus> inactiveStatuses,
            @Param("pendingStatus") BookingStatus pendingStatus, @Param("now") LocalDateTime now);

    /**
     * Seats held by active bookings on a segment: confirmed ones and pending holds that have not expired yet. V14: a
     * check-in cart seat (HELD) counts only until its held_until.
     */
    @Query("select bs.aircraftSeat.id from BookingSeat bs join bs.bookingFlight.booking b "
            + "where bs.flightSegment.id = :segmentId and b.status not in :inactiveStatuses "
            + "and (b.status <> :pendingStatus or b.expiresAt is null or b.expiresAt > :now) "
            + "and (bs.status = com.flightplatform.backend.entity.BookingSeatStatus.ASSIGNED or bs.heldUntil > :now)")
    java.util.List<Long> findActiveHeldSeatIds(@Param("segmentId") Long segmentId,
            @Param("inactiveStatuses") Collection<BookingStatus> inactiveStatuses,
            @Param("pendingStatus") BookingStatus pendingStatus, @Param("now") LocalDateTime now);

    List<BookingSeat> findByFlight_Id(Long flightId);
    List<BookingSeat> findByBookingFlight_Id(Long bookingFlightId);
    List<BookingSeat> findByFlightSegment_Id(Long segmentId);
    List<BookingSeat> findByFlightSegment_IdIn(Collection<Long> segmentIds);
    List<BookingSeat> findByBookingFlight_Booking_Id(Long bookingId);
    boolean existsByAircraftSeat_Id(Long aircraftSeatId);
    boolean existsByAircraftSeat_Aircraft_Id(Long aircraftId);

    @Query(value = """
            select seat from BookingSeat seat
            where seat.flightSegment is not null and seat.flightSegment.airline.id = :airlineId
            and (:flightId is null or seat.flight.id = :flightId)
            and (:segmentId is null or seat.flightSegment.id = :segmentId)
            and (:bookingStatus is null or seat.bookingFlight.booking.status = :bookingStatus)
            and (:departureFrom is null or (seat.flightSegment.departureTime >= :departureFrom and seat.flightSegment.departureTime < :departureTo))
            and (:search is null or lower(seat.bookingFlight.booking.bookingReference) like concat('%', :search, '%')
                or lower(seat.passenger.firstName) like concat('%', :search, '%')
                or lower(seat.passenger.lastName) like concat('%', :search, '%')
                or lower(concat(seat.passenger.firstName, ' ', seat.passenger.lastName)) like concat('%', :search, '%'))
            """,
            countQuery = """
            select count(seat.id) from BookingSeat seat
            where seat.flightSegment is not null and seat.flightSegment.airline.id = :airlineId
            and (:flightId is null or seat.flight.id = :flightId)
            and (:segmentId is null or seat.flightSegment.id = :segmentId)
            and (:bookingStatus is null or seat.bookingFlight.booking.status = :bookingStatus)
            and (:departureFrom is null or (seat.flightSegment.departureTime >= :departureFrom and seat.flightSegment.departureTime < :departureTo))
            and (:search is null or lower(seat.bookingFlight.booking.bookingReference) like concat('%', :search, '%')
                or lower(seat.passenger.firstName) like concat('%', :search, '%')
                or lower(seat.passenger.lastName) like concat('%', :search, '%')
                or lower(concat(seat.passenger.firstName, ' ', seat.passenger.lastName)) like concat('%', :search, '%'))
            """)
    Page<BookingSeat> findManifestForAirline(@Param("airlineId") Long airlineId, @Param("search") String search,
            @Param("flightId") Long flightId, @Param("segmentId") Long segmentId,
            @Param("departureFrom") LocalDateTime departureFrom, @Param("departureTo") LocalDateTime departureTo,
            @Param("bookingStatus") BookingStatus bookingStatus, Pageable pageable);
    boolean existsByPassenger_Id(Long passengerId);
    boolean existsByFlight_IdAndAircraftSeat_Id(Long flightId, Long aircraftSeatId);
    boolean existsByFlightSegment_IdAndAircraftSeat_Id(Long segmentId, Long aircraftSeatId);
    boolean existsByBookingFlight_IdAndPassenger_Id(Long bookingFlightId, Long passengerId);
    boolean existsByBookingFlight_IdAndFlightSegment_IdAndPassenger_Id(Long bookingFlightId, Long segmentId, Long passengerId);
    long countByFlight_Id(Long flightId);
    long countByFlightSegment_Id(Long segmentId);
    long deleteByBookingFlight_Booking_Id(Long bookingId);

    /** V14: removes check-in cart seats whose hold has passed, so the seat can be sold again (callers hold the flight lock). */
    @org.springframework.data.jpa.repository.Modifying(flushAutomatically = true, clearAutomatically = false)
    @Query("delete from BookingSeat bs where bs.status = com.flightplatform.backend.entity.BookingSeatStatus.HELD "
            + "and bs.heldUntil <= :now and bs.flightSegment.id in :segmentIds")
    int deleteExpiredHolds(@Param("segmentIds") Collection<Long> segmentIds, @Param("now") LocalDateTime now);

    /** V14: the cleanup job's variant of {@link #deleteExpiredHolds} for every segment. */
    @org.springframework.data.jpa.repository.Modifying(flushAutomatically = true)
    @Query("delete from BookingSeat bs where bs.status = com.flightplatform.backend.entity.BookingSeatStatus.HELD and bs.heldUntil <= :now")
    int deleteAllExpiredHolds(@Param("now") LocalDateTime now);

    /** V14: every seat still HELD by one direction (the check-in cart of that direction). */
    List<BookingSeat> findByBookingFlight_IdAndStatus(Long bookingFlightId, com.flightplatform.backend.entity.BookingSeatStatus status);
    Optional<BookingSeat> findByBookingFlight_IdAndPassenger_Id(Long bookingFlightId, Long passengerId);
    Optional<BookingSeat> findByBookingFlight_IdAndFlightSegment_IdAndPassenger_Id(Long bookingFlightId, Long segmentId, Long passengerId);
}
