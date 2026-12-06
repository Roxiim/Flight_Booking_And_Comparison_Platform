package com.flightplatform.backend.repository;

import com.flightplatform.backend.entity.BookingAddon;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import java.util.Optional;

public interface BookingAddonRepository extends JpaRepository<BookingAddon, Long> {
    List<BookingAddon> findByBookingFlight_Id(Long bookingFlightId);

    /** Check-in summaries: [bookingFlightId, passengerId] of the per-passenger add-ons with this system code. */
    @org.springframework.data.jpa.repository.Query("select ba.bookingFlight.id, ba.passenger.id from BookingAddon ba "
            + "where ba.bookingFlight.id in :bookingFlightIds and ba.passenger is not null and ba.addon.code = :code")
    List<Object[]> findPassengerIdsWithAddonCode(@org.springframework.data.repository.query.Param("bookingFlightIds") java.util.Collection<Long> bookingFlightIds,
                                                 @org.springframework.data.repository.query.Param("code") String code);
    List<BookingAddon> findByBookingFlight_Booking_Id(Long bookingId);
    boolean existsByAddon_Id(Long addonId);
    Optional<BookingAddon> findByBookingFlight_IdAndAddon_IdAndPassenger_Id(Long bookingFlightId, Long addonId, Long passengerId);
    Optional<BookingAddon> findByBookingFlight_IdAndAddon_IdAndPassengerIsNull(Long bookingFlightId, Long addonId);
    long deleteByPassenger_Id(Long passengerId);
    boolean existsByBookingFlight_IdAndPassenger_IdAndAddon_Code(Long bookingFlightId, Long passengerId, String code);
}
