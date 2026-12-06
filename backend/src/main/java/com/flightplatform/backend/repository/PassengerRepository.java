package com.flightplatform.backend.repository;

import com.flightplatform.backend.entity.Passenger;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import java.util.List;

public interface PassengerRepository extends JpaRepository<Passenger, Long> {
    List<Passenger> findByBooking_Id(Long bookingId);

    /** Check-in summaries: [bookingId, passengerId] of many bookings. */
    @Query("select p.booking.id, p.id from Passenger p where p.booking.id in :bookingIds")
    List<Object[]> findIdsByBookingIds(@org.springframework.data.repository.query.Param("bookingIds") java.util.Collection<Long> bookingIds);
    long countByBooking_Id(Long bookingId);

    interface BookingCount { Long getBookingId(); long getTotal(); }
    @org.springframework.data.jpa.repository.Query("select p.booking.id as bookingId, count(p) as total from Passenger p where p.booking.id in :ids group by p.booking.id")
    List<BookingCount> countByBookingIds(@org.springframework.data.repository.query.Param("ids") java.util.Collection<Long> ids);

    @Query("""
            select count(distinct passenger.id) from Passenger passenger
            where exists (select bf.id from BookingFlight bf
                          where bf.booking = passenger.booking
                          and exists (select segment.id from FlightSegment segment
                                      where segment.flight = bf.flight and segment.airline.id = :airlineId))
            """)
    long countDistinctForAirline(@Param("airlineId") Long airlineId);

    interface CabinOccupancy { Long getSegmentId(); com.flightplatform.backend.entity.CabinClass getCabinClass(); long getPassengers(); }

    /**
     * Check-in phase 1: passengers of active bookings on each segment, per cabin. A passenger counts in the cabin of the
     * seat chosen on that segment, otherwise in the cabin of the booking direction (booking_flights.cabin_class).
     */
    @Query("""
            select fs.id as segmentId, coalesce(seatCabin.cabinClass, bf.cabinClass) as cabinClass, count(p.id) as passengers
            from BookingFlight bf join bf.booking b
            join Passenger p on p.booking = b
            join FlightSegment fs on fs.flight = bf.flight
            left join BookingSeat bs on bs.bookingFlight = bf and bs.passenger = p and bs.flightSegment = fs
                and (bs.status = com.flightplatform.backend.entity.BookingSeatStatus.ASSIGNED or bs.heldUntil > :now)
            left join bs.aircraftSeat seatCabin
            where fs.id in :segmentIds and b.status not in :inactiveStatuses
            and (b.status <> :pendingStatus or b.expiresAt is null or b.expiresAt > :now)
            group by fs.id, coalesce(seatCabin.cabinClass, bf.cabinClass)
            """)
    List<CabinOccupancy> countActivePassengersBySegment(@Param("segmentIds") java.util.Collection<Long> segmentIds,
            @Param("inactiveStatuses") java.util.Collection<com.flightplatform.backend.entity.BookingStatus> inactiveStatuses,
            @Param("pendingStatus") com.flightplatform.backend.entity.BookingStatus pendingStatus,
            @Param("now") java.time.LocalDateTime now);

    String MANIFEST_FROM = """
            from Passenger p
            join BookingFlight bf on bf.booking = p.booking
            join bf.booking b
            join FlightSegment fs on fs.flight = bf.flight
            left join BookingSeat bs on bs.bookingFlight = bf and bs.passenger = p and bs.flightSegment = fs
                and bs.status = com.flightplatform.backend.entity.BookingSeatStatus.ASSIGNED
            left join bs.aircraftSeat seat
            left join BoardingPass pass on pass.passenger = p and pass.flightSegment = fs
                and pass.status = com.flightplatform.backend.entity.BoardingPassStatus.VALID
            where fs.airline.id = :airlineId
            and (:checkedIn is null or (:checkedIn = true and pass.id is not null) or (:checkedIn = false and pass.id is null))
            and (:flightId is null or bf.flight.id = :flightId)
            and (:segmentId is null or fs.id = :segmentId)
            and (:bookingStatus is null or b.status = :bookingStatus)
            and (:departureFrom is null or (fs.departureTime >= :departureFrom and fs.departureTime < :departureTo))
            and (:search is null or lower(b.bookingReference) like concat('%', :search, '%')
                or lower(p.firstName) like concat('%', :search, '%')
                or lower(p.lastName) like concat('%', :search, '%')
                or lower(concat(p.firstName, ' ', p.lastName)) like concat('%', :search, '%'))
            """;

    /**
     * Check-in phase 1 (d): the airline manifest has one row per passenger and own segment, with the seat when there
     * is one; passengers without a seat are listed too. Check-in phase 4: with the valid boarding pass of the passenger on
     * that segment, if checked in. Each row is {Passenger, BookingFlight, FlightSegment, BookingSeat|null, BoardingPass|null}.
     */
    @Query(value = "select p, bf, fs, bs, pass " + MANIFEST_FROM, countQuery = "select count(p) " + MANIFEST_FROM)
    org.springframework.data.domain.Page<Object[]> findManifestForAirline(@Param("airlineId") Long airlineId, @Param("search") String search,
            @Param("flightId") Long flightId, @Param("segmentId") Long segmentId,
            @Param("departureFrom") java.time.LocalDateTime departureFrom, @Param("departureTo") java.time.LocalDateTime departureTo,
            @Param("bookingStatus") com.flightplatform.backend.entity.BookingStatus bookingStatus,
            @Param("checkedIn") Boolean checkedIn,
            org.springframework.data.domain.Pageable pageable);
}
