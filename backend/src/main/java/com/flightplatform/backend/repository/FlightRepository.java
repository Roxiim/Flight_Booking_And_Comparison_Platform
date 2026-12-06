package com.flightplatform.backend.repository;

import com.flightplatform.backend.entity.Flight;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.Lock;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.Query;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Collection;
import java.time.LocalDate;
import org.springframework.data.repository.query.Param;

public interface FlightRepository extends JpaRepository<Flight, Long>, JpaSpecificationExecutor<Flight> {
    java.util.Optional<Flight> findBySchedule_IdAndScheduleDate(Long scheduleId, LocalDate scheduleDate);
    long countBySchedule_Id(Long scheduleId);
    List<Flight> findBySchedule_IdInAndScheduleDateBetween(Collection<Long> scheduleIds, LocalDate from, LocalDate to);
    boolean existsByAirline_Id(Long airlineId);
    boolean existsByAircraft_Id(Long aircraftId);
    long countByAircraft_Id(Long aircraftId);
    List<Flight> findByAirline_Id(Long airlineId);
    List<Flight> findByAirline_IdOrderByDepartureTimeAsc(Long airlineId);
    long countByAirline_Id(Long airlineId);
    long countByDepartureTimeAfterAndStatusIn(LocalDateTime after, Collection<com.flightplatform.backend.entity.FlightStatus> statuses);
    long countByAirline_IdAndStatus(Long airlineId, com.flightplatform.backend.entity.FlightStatus status);
    long countByAirline_IdAndStatusIn(Long airlineId, Collection<com.flightplatform.backend.entity.FlightStatus> statuses);
    long countByAirline_IdAndDepartureTimeAfterAndStatusIn(Long airlineId, LocalDateTime after,
            Collection<com.flightplatform.backend.entity.FlightStatus> statuses);
    List<Flight> findTop8ByAirline_IdAndDepartureTimeAfterAndStatusInOrderByDepartureTimeAsc(
            Long airlineId, LocalDateTime after, Collection<com.flightplatform.backend.entity.FlightStatus> statuses);
    List<Flight> findByOriginAirport_IataCodeAndDestinationAirport_IataCodeAndDepartureTimeBetween(
            String originIataCode, String destinationIataCode, LocalDateTime from, LocalDateTime to);

    @EntityGraph(attributePaths = {"airline", "aircraft", "originAirport", "destinationAirport",
            "segments", "segments.airline", "segments.aircraft", "segments.originAirport", "segments.destinationAirport"})
    java.util.Optional<Flight> findWithDetailsById(Long id);

    @EntityGraph(attributePaths = {"airline", "aircraft", "originAirport", "destinationAirport",
            "segments", "segments.airline", "segments.aircraft", "segments.originAirport", "segments.destinationAirport"})
    @Query("select distinct f from Flight f where upper(f.originAirport.iataCode) = upper(:origin) "
            + "and upper(f.destinationAirport.iataCode) = upper(:destination) "
            + "and f.departureTime >= :from and f.departureTime < :to "
            + "and f.status in :statuses and f.itineraryComplete = true")
    List<Flight> findSearchCandidates(@Param("origin") String origin, @Param("destination") String destination,
                                      @Param("from") LocalDateTime from, @Param("to") LocalDateTime to,
                                      @Param("statuses") Collection<com.flightplatform.backend.entity.FlightStatus> statuses);

    @EntityGraph(attributePaths = {"airline", "aircraft", "originAirport", "destinationAirport",
            "segments", "segments.airline", "segments.aircraft", "segments.originAirport", "segments.destinationAirport"})
    @Query("select distinct f from Flight f where upper(f.originAirport.iataCode) = upper(:origin) "
            + "and upper(f.destinationAirport.iataCode) = upper(:destination) "
            + "and f.departureTime >= :from and f.departureTime < :to "
            + "and f.status in :statuses and f.itineraryComplete = true")
    List<Flight> findSearchCandidatesInRange(@Param("origin") String origin, @Param("destination") String destination,
                                      @Param("from") LocalDateTime from, @Param("to") LocalDateTime to,
                                      @Param("statuses") Collection<com.flightplatform.backend.entity.FlightStatus> statuses);

    @EntityGraph(attributePaths = {"airline", "aircraft", "originAirport", "destinationAirport",
            "segments", "segments.airline", "segments.aircraft", "segments.originAirport", "segments.destinationAirport"})
    @Query("select distinct f from Flight f where f.id in :ids")
    List<Flight> findSearchDetailsByIdIn(@Param("ids") Collection<Long> ids);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select f from Flight f where f.id = :id")
    java.util.Optional<Flight> findByIdForUpdate(@Param("id") Long id);

    /** M-3: future flights of one schedule, locked while a schedule change rewrites them. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select f from Flight f where f.schedule.id = :scheduleId and f.scheduleDate >= :from order by f.scheduleDate")
    List<Flight> findScheduleFlightsForUpdate(@Param("scheduleId") Long scheduleId, @Param("from") LocalDate from);

    /** M-3: generated dates of one schedule (the generator reads them after locking the schedule). */
    @Query("select f.scheduleDate from Flight f where f.schedule.id = :scheduleId and f.scheduleDate between :from and :to")
    List<LocalDate> findScheduleDates(@Param("scheduleId") Long scheduleId, @Param("from") LocalDate from, @Param("to") LocalDate to);

    /** M-3: upcoming open flights per schedule, for the admin list. */
    @Query("""
            select f.schedule.id, count(f) from Flight f
            where f.schedule.id in :scheduleIds and f.scheduleDate >= :from
              and f.status in (com.flightplatform.backend.entity.FlightStatus.SCHEDULED, com.flightplatform.backend.entity.FlightStatus.DELAYED)
            group by f.schedule.id
            """)
    List<Object[]> countUpcomingBySchedule(@Param("scheduleIds") Collection<Long> scheduleIds, @Param("from") LocalDate from);

    /** M-3: upcoming flights per schedule that hold a booking other than an expired hold. */
    @Query("""
            select f.schedule.id, count(distinct f.id) from BookingFlight bf join bf.flight f
            where f.schedule.id in :scheduleIds and f.scheduleDate >= :from
              and bf.booking.status <> com.flightplatform.backend.entity.BookingStatus.EXPIRED
            group by f.schedule.id
            """)
    List<Object[]> countBookedUpcomingBySchedule(@Param("scheduleIds") Collection<Long> scheduleIds, @Param("from") LocalDate from);

    /** M-3: removes generated flights that have no bookings (their legs, fares and offers go first). */
    @org.springframework.data.jpa.repository.Modifying
    @Query("delete from Flight f where f.id in :ids")
    int deleteAllByIdIn(@Param("ids") Collection<Long> ids);
}
