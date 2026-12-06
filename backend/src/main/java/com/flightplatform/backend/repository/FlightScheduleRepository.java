package com.flightplatform.backend.repository;

import com.flightplatform.backend.entity.FlightSchedule;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;

public interface FlightScheduleRepository extends JpaRepository<FlightSchedule, Long> {
    @EntityGraph(attributePaths = {"airline", "aircraft", "aircraft.airline", "originAirport", "destinationAirport",
            "connectionAirport", "connectionAirline", "connectionAircraft", "connectionAircraft.airline", "operatingDays"})
    List<FlightSchedule> findByActiveTrue();

    @org.springframework.data.jpa.repository.Query("select count(s) > 0 from FlightSchedule s where s.aircraft.id = :aircraftId or s.connectionAircraft.id = :aircraftId")
    boolean existsForAircraft(@org.springframework.data.repository.query.Param("aircraftId") Long aircraftId);

    /** M-3: serializes the admin's schedule changes and the generator's run for the same schedule. */
    @org.springframework.data.jpa.repository.Lock(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
    @org.springframework.data.jpa.repository.Query("select s from FlightSchedule s where s.id = :id")
    java.util.Optional<FlightSchedule> findByIdForUpdate(@org.springframework.data.repository.query.Param("id") Long id);

    java.util.Optional<FlightSchedule> findByIdAndAirline_Id(Long id, Long airlineId);

    List<FlightSchedule> findByAirline_IdAndActiveTrue(Long airlineId);

    @org.springframework.data.jpa.repository.Query(value = """
            select s from FlightSchedule s join s.originAirport o join s.destinationAirport d left join s.connectionAirport c
            where s.airline.id = :airlineId and (:active is null or s.active = :active)
              and (:search is null or lower(s.flightNumber) like :search or lower(coalesce(s.connectionFlightNumber, '')) like :search
                   or lower(o.iataCode) like :search or lower(d.iataCode) like :search or lower(coalesce(c.iataCode, '')) like :search
                   or lower(o.city) like :search or lower(d.city) like :search)
            """, countQuery = """
            select count(s) from FlightSchedule s join s.originAirport o join s.destinationAirport d left join s.connectionAirport c
            where s.airline.id = :airlineId and (:active is null or s.active = :active)
              and (:search is null or lower(s.flightNumber) like :search or lower(coalesce(s.connectionFlightNumber, '')) like :search
                   or lower(o.iataCode) like :search or lower(d.iataCode) like :search or lower(coalesce(c.iataCode, '')) like :search
                   or lower(o.city) like :search or lower(d.city) like :search)
            """)
    org.springframework.data.domain.Page<FlightSchedule> searchForAirline(@org.springframework.data.repository.query.Param("airlineId") Long airlineId,
            @org.springframework.data.repository.query.Param("active") Boolean active,
            @org.springframework.data.repository.query.Param("search") String search,
            org.springframework.data.domain.Pageable pageable);
}
