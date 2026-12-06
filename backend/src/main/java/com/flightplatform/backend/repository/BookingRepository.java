package com.flightplatform.backend.repository;

import com.flightplatform.backend.entity.Booking;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import jakarta.persistence.LockModeType;
import java.util.List;
import java.util.Optional;
import java.time.LocalDateTime;
import com.flightplatform.backend.entity.BookingStatus;
import com.flightplatform.backend.entity.PaymentStatus;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

public interface BookingRepository extends JpaRepository<Booking, Long> {
    List<Booking> findByUser_Id(Long userId);
    Optional<Booking> findByBookingReference(String bookingReference);
    boolean existsByBookingReference(String bookingReference);

    @org.springframework.data.jpa.repository.EntityGraph(attributePaths = "user")
    @Query(value = "select distinct b from Booking b join b.user u where "
            + "(:status is null or b.status = :status) and "
            + "(:search is null or lower(b.bookingReference) like concat('%', :search, '%') "
            + "or lower(u.email) like concat('%', :search, '%') "
            + "or lower(concat(u.firstName, ' ', u.lastName)) like concat('%', :search, '%') "
            + "or exists (select p.id from Passenger p where p.booking = b and "
            + "(lower(p.firstName) like concat('%', :search, '%') or lower(p.lastName) like concat('%', :search, '%'))))",
            countQuery = "select count(distinct b.id) from Booking b join b.user u where "
                    + "(:status is null or b.status = :status) and "
                    + "(:search is null or lower(b.bookingReference) like concat('%', :search, '%') "
                    + "or lower(u.email) like concat('%', :search, '%') "
                    + "or lower(concat(u.firstName, ' ', u.lastName)) like concat('%', :search, '%') "
                    + "or exists (select p.id from Passenger p where p.booking = b and "
                    + "(lower(p.firstName) like concat('%', :search, '%') or lower(p.lastName) like concat('%', :search, '%'))))")
    Page<Booking> findForPlatformAdmin(@Param("search") String search, @Param("status") BookingStatus status,
                                       Pageable pageable);

    @Query(value = """
            select distinct b from Booking b
            where exists (select bf.id from BookingFlight bf where bf.booking = b and exists
                (select segment.id from FlightSegment segment where segment.flight = bf.flight and segment.airline.id = :airlineId))
            and (:bookingStatus is null or b.status = :bookingStatus)
            and (:paymentStatus is null or exists (select p.id from Payment p where p.booking = b and p.status = :paymentStatus and p.checkinOrder is null))
            and (:search is null or lower(b.bookingReference) like concat('%', :search, '%')
                or exists (select passenger.id from Passenger passenger where passenger.booking = b and
                    (lower(passenger.firstName) like concat('%', :search, '%') or lower(passenger.lastName) like concat('%', :search, '%')
                    or lower(concat(passenger.firstName, ' ', passenger.lastName)) like concat('%', :search, '%'))))
            and (:flightNumber is null or exists (select segment.id from FlightSegment segment join BookingFlight bf on bf.flight = segment.flight
                where bf.booking = b and segment.airline.id = :airlineId and lower(segment.flightNumber) like concat('%', :flightNumber, '%')))
            and (:origin is null or exists (select segment.id from FlightSegment segment join BookingFlight bf on bf.flight = segment.flight
                where bf.booking = b and segment.airline.id = :airlineId and upper(segment.originAirport.iataCode) = :origin))
            and (:destination is null or exists (select segment.id from FlightSegment segment join BookingFlight bf on bf.flight = segment.flight
                where bf.booking = b and segment.airline.id = :airlineId and upper(segment.destinationAirport.iataCode) = :destination))
            and (:departureFrom is null or exists (select segment.id from FlightSegment segment join BookingFlight bf on bf.flight = segment.flight
                where bf.booking = b and segment.airline.id = :airlineId and segment.departureTime >= :departureFrom and segment.departureTime < :departureTo))
            """,
            countQuery = """
            select count(distinct b.id) from Booking b
            where exists (select bf.id from BookingFlight bf where bf.booking = b and exists
                (select segment.id from FlightSegment segment where segment.flight = bf.flight and segment.airline.id = :airlineId))
            and (:bookingStatus is null or b.status = :bookingStatus)
            and (:paymentStatus is null or exists (select p.id from Payment p where p.booking = b and p.status = :paymentStatus and p.checkinOrder is null))
            and (:search is null or lower(b.bookingReference) like concat('%', :search, '%')
                or exists (select passenger.id from Passenger passenger where passenger.booking = b and
                    (lower(passenger.firstName) like concat('%', :search, '%') or lower(passenger.lastName) like concat('%', :search, '%')
                    or lower(concat(passenger.firstName, ' ', passenger.lastName)) like concat('%', :search, '%'))))
            and (:flightNumber is null or exists (select segment.id from FlightSegment segment join BookingFlight bf on bf.flight = segment.flight
                where bf.booking = b and segment.airline.id = :airlineId and lower(segment.flightNumber) like concat('%', :flightNumber, '%')))
            and (:origin is null or exists (select segment.id from FlightSegment segment join BookingFlight bf on bf.flight = segment.flight
                where bf.booking = b and segment.airline.id = :airlineId and upper(segment.originAirport.iataCode) = :origin))
            and (:destination is null or exists (select segment.id from FlightSegment segment join BookingFlight bf on bf.flight = segment.flight
                where bf.booking = b and segment.airline.id = :airlineId and upper(segment.destinationAirport.iataCode) = :destination))
            and (:departureFrom is null or exists (select segment.id from FlightSegment segment join BookingFlight bf on bf.flight = segment.flight
                where bf.booking = b and segment.airline.id = :airlineId and segment.departureTime >= :departureFrom and segment.departureTime < :departureTo))
            """)
    Page<Booking> findForAirline(@Param("airlineId") Long airlineId, @Param("search") String search,
            @Param("flightNumber") String flightNumber, @Param("origin") String origin,
            @Param("destination") String destination, @Param("departureFrom") LocalDateTime departureFrom,
            @Param("departureTo") LocalDateTime departureTo, @Param("bookingStatus") BookingStatus bookingStatus,
            @Param("paymentStatus") PaymentStatus paymentStatus, Pageable pageable);

    @Query("select count(distinct b.id) from Booking b where exists (select bf.id from BookingFlight bf where bf.booking = b and exists "
            + "(select segment.id from FlightSegment segment where segment.flight = bf.flight and segment.airline.id = :airlineId))")
    long countForAirline(@Param("airlineId") Long airlineId);

    @Query("select count(distinct b.id) from Booking b where b.status = :status and exists "
            + "(select bf.id from BookingFlight bf where bf.booking = b and exists "
            + "(select segment.id from FlightSegment segment where segment.flight = bf.flight and segment.airline.id = :airlineId))")
    long countForAirlineByStatus(@Param("airlineId") Long airlineId, @Param("status") BookingStatus status);

    @Query("select case when count(distinct b.id) > 0 then true else false end from Booking b where b.id = :bookingId and exists "
            + "(select bf.id from BookingFlight bf where bf.booking = b and exists "
            + "(select segment.id from FlightSegment segment where segment.flight = bf.flight and segment.airline.id = :airlineId))")
    boolean existsForAirline(@Param("bookingId") Long bookingId, @Param("airlineId") Long airlineId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select b from Booking b where b.id = :id")
    Optional<Booking> findByIdForUpdate(@Param("id") Long id);

    /** D6: pending holds whose 15-minute reservation window has passed. */
    @Query("select b.id from Booking b where b.status = :status and b.expiresAt is not null and b.expiresAt <= :now")
    List<Long> findIdsByStatusAndExpiresAtNotAfter(@Param("status") BookingStatus status, @Param("now") java.time.LocalDateTime now);
}
