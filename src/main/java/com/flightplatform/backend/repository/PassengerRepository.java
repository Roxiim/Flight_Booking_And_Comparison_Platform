package com.flightplatform.backend.repository;

import com.flightplatform.backend.entity.Passenger;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import java.util.List;

public interface PassengerRepository extends JpaRepository<Passenger, Long> {
    List<Passenger> findByBooking_Id(Long bookingId);
    long countByBooking_Id(Long bookingId);

    @Query("""
            select count(distinct passenger.id) from Passenger passenger
            where exists (select bf.id from BookingFlight bf
                          where bf.booking = passenger.booking
                          and exists (select segment.id from FlightSegment segment
                                      where segment.flight = bf.flight and segment.airline.id = :airlineId))
            """)
    long countDistinctForAirline(@Param("airlineId") Long airlineId);
}
