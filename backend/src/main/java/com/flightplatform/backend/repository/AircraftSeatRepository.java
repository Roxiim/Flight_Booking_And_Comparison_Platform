package com.flightplatform.backend.repository;

import com.flightplatform.backend.entity.AircraftSeat;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import java.util.Collection;

public interface AircraftSeatRepository extends JpaRepository<AircraftSeat, Long> {
    List<AircraftSeat> findByAircraft_Id(Long aircraftId);
    List<AircraftSeat> findByAircraft_IdIn(Collection<Long> aircraftIds);
    boolean existsByAircraft_IdAndSeatNumberIgnoreCase(Long aircraftId, String seatNumber);
    boolean existsByAircraft_IdAndSeatNumberIgnoreCaseAndIdNot(Long aircraftId, String seatNumber, Long id);
    boolean existsByAircraft_IdAndSeatColumnIgnoreCaseAndRowNumber(Long aircraftId, String seatColumn, int rowNumber);
    boolean existsByAircraft_IdAndSeatColumnIgnoreCaseAndRowNumberAndIdNot(Long aircraftId, String seatColumn, int rowNumber, Long id);
    long countByAircraft_Id(Long aircraftId);

    /** DA-8: the seats of an aircraft that no flight uses any more. */
    @org.springframework.data.jpa.repository.Modifying(clearAutomatically = true, flushAutomatically = true)
    @org.springframework.data.jpa.repository.Query("delete from AircraftSeat s where s.aircraft.id = :aircraftId")
    int deleteAllForAircraft(@org.springframework.data.repository.query.Param("aircraftId") Long aircraftId);
}
