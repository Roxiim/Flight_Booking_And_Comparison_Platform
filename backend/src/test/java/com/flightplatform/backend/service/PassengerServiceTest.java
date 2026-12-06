package com.flightplatform.backend.service;

import com.flightplatform.backend.entity.Booking;
import com.flightplatform.backend.entity.BookingStatus;
import com.flightplatform.backend.entity.Passenger;
import com.flightplatform.backend.exception.BusinessRuleException;
import com.flightplatform.backend.exception.InvalidOperationException;
import com.flightplatform.backend.repository.BookingRepository;
import com.flightplatform.backend.repository.BookingSeatRepository;
import com.flightplatform.backend.repository.PassengerRepository;
import com.flightplatform.backend.repository.BookingAddonRepository;
import com.flightplatform.backend.repository.BookingFlightRepository;
import com.flightplatform.backend.repository.FlightRepository;
import com.flightplatform.backend.repository.FlightSegmentRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import java.time.LocalDate;
import java.util.Optional;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class PassengerServiceTest {
    @Mock PassengerRepository passengers;
    @Mock BookingRepository bookings;
    @Mock BookingSeatRepository seats;
    @Mock BookingAddonRepository addons;
    @Mock BookingService bookingService;
    @Mock BookingFlightRepository bookingFlights;
    @Mock FlightRepository flights;
    @Mock FlightSegmentRepository flightSegments;
    @Mock SeatCapacityService seatCapacityService;
    @InjectMocks PassengerService service;

    @Test void createsPassengerForPendingBooking() {
        Booking booking = new Booking(); booking.setId(2L); booking.setStatus(BookingStatus.PENDING);
        Passenger passenger = passenger();
        when(bookings.findByIdForUpdate(2L)).thenReturn(Optional.of(booking));
        when(passengers.saveAndFlush(passenger)).thenReturn(passenger);
        assertSame(passenger, service.create(2L, passenger));
        assertSame(booking, passenger.getBooking());
    }

    @Test void rejectsFutureDateOfBirth() {
        Passenger passenger = passenger(); passenger.setDateOfBirth(LocalDate.now().plusDays(1));
        assertThrows(BusinessRuleException.class, () -> service.create(2L, passenger));
        verifyNoInteractions(bookings);
    }

    @Test void acceptsTheMaximumSupportedPassengerAgeAndNormalizesInternationalPhone() {
        Booking booking = new Booking(); booking.setId(2L); booking.setStatus(BookingStatus.PENDING);
        Passenger passenger = passenger(); passenger.setDateOfBirth(LocalDate.now().minusYears(120));
        passenger.setPhoneNumber("0040 (721) 234-567");
        when(bookings.findByIdForUpdate(2L)).thenReturn(Optional.of(booking));
        when(passengers.saveAndFlush(passenger)).thenReturn(passenger);

        service.create(2L, passenger);

        assertEquals("+40721234567", passenger.getPhoneNumber());
    }

    @Test void rejectsPassengerOlderThan120Years() {
        Passenger passenger = passenger(); passenger.setDateOfBirth(LocalDate.now().minusYears(120).minusDays(1));
        passenger.setPhoneNumber("+40721234567");
        assertThrows(BusinessRuleException.class, () -> service.create(2L, passenger));
        verifyNoInteractions(bookings);
    }

    @Test void rejectsMissingAndInvalidInternationalPhoneNumbers() {
        Passenger missing = passenger(); missing.setPhoneNumber(" ");
        assertThrows(BusinessRuleException.class, () -> service.create(2L, missing));
        Passenger malformed = passenger(); malformed.setPhoneNumber("+40 12");
        assertThrows(BusinessRuleException.class, () -> service.create(2L, malformed));
        verifyNoInteractions(bookings);
    }

    @Test void refusesPassengerUpdatesAfterConfirmation() {
        Booking booking = new Booking(); booking.setStatus(BookingStatus.CONFIRMED);
        when(bookings.findByIdForUpdate(2L)).thenReturn(Optional.of(booking));
        assertThrows(InvalidOperationException.class, () -> service.update(2L, 9L, passenger()));
        verify(passengers, never()).findById(any());
    }

    private static Passenger passenger() {
        Passenger passenger = new Passenger(); passenger.setFirstName("Ada"); passenger.setLastName("Lovelace");
        passenger.setDateOfBirth(LocalDate.now().minusYears(35)); passenger.setPhoneNumber("+447700900123"); return passenger;
    }
}
