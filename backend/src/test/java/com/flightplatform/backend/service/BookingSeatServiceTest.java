package com.flightplatform.backend.service;

import com.flightplatform.backend.entity.*;
import com.flightplatform.backend.exception.DuplicateResourceException;
import com.flightplatform.backend.repository.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import java.math.BigDecimal;
import java.util.Optional;
import java.time.LocalDateTime;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class BookingSeatServiceTest {
    @Mock BookingSeatRepository bookingSeats;
    @Mock BookingFlightRepository bookingFlights;
    @Mock BookingRepository bookings;
    @Mock PassengerRepository passengers;
    @Mock AircraftSeatRepository aircraftSeats;
    @Mock FlightRepository flights;
    @Mock FlightSegmentRepository flightSegments;
    @Mock BookingService bookingService;
    @Mock SeatCapacityService seatCapacityService;
    @Mock BookingAddonRepository bookingAddons;
    @InjectMocks BookingSeatService service;

    @Test void reservesSeatAndRecalculatesBookingTotal() {
        Fixture f = fixture();
        when(bookingFlights.findById(11L)).thenReturn(Optional.of(f.bookingFlight));
        when(flights.findByIdForUpdate(3L)).thenReturn(Optional.of(f.flight));
        when(flightSegments.findById(12L)).thenReturn(Optional.of(f.segment));
        when(bookings.findByIdForUpdate(5L)).thenReturn(Optional.of(f.booking));
        when(passengers.findById(8L)).thenReturn(Optional.of(f.passenger));
        when(aircraftSeats.findById(9L)).thenReturn(Optional.of(f.seat));
        when(bookingSeats.existsByFlightSegment_IdAndAircraftSeat_Id(12L, 9L)).thenReturn(false);
        when(bookingSeats.existsByBookingFlight_IdAndFlightSegment_IdAndPassenger_Id(11L, 12L, 8L)).thenReturn(false);
        when(bookingSeats.saveAndFlush(any(BookingSeat.class))).thenAnswer(invocation -> invocation.getArgument(0));
        BookingSeat result = service.reserveSeat(11L, 12L, 8L, 9L, new BigDecimal("12.00"));
        assertSame(f.flight, result.getFlight());
        assertSame(f.segment, result.getFlightSegment());
        // check-in phase 1: the server price (aircraft standard 8.00 + surcharge 0.00) wins over the 12.00 sent by the client
        assertEquals(new BigDecimal("8.00"), result.getSeatPrice(), "seat price is not client-controlled");
        verify(bookingService).recalculateTotal(5L);
    }

    @Test void preventsDoubleBookingForFlightSeat() {
        Fixture f = fixture();
        when(bookingFlights.findById(11L)).thenReturn(Optional.of(f.bookingFlight));
        when(flights.findByIdForUpdate(3L)).thenReturn(Optional.of(f.flight));
        when(flightSegments.findById(12L)).thenReturn(Optional.of(f.segment));
        when(bookings.findByIdForUpdate(5L)).thenReturn(Optional.of(f.booking));
        when(passengers.findById(8L)).thenReturn(Optional.of(f.passenger));
        when(aircraftSeats.findById(9L)).thenReturn(Optional.of(f.seat));
        when(bookingSeats.existsByFlightSegment_IdAndAircraftSeat_Id(12L, 9L)).thenReturn(true);
        assertThrows(DuplicateResourceException.class, () -> service.reserveSeat(11L, 12L, 8L, 9L, BigDecimal.ZERO));
        verify(bookingSeats, never()).saveAndFlush(any());
    }

    @Test void samePassengerMaySelectASeatOnEachConnectingSegment() {
        Fixture f = fixture();
        Airline partner = new Airline(); partner.setId(14L);
        Aircraft secondAircraft = new Aircraft(); secondAircraft.setId(15L); secondAircraft.setAirline(partner);
        FlightSegment secondSegment = new FlightSegment(); secondSegment.setId(13L); secondSegment.setFlight(f.flight); secondSegment.setAircraft(secondAircraft);
        AircraftSeat secondSeat = new AircraftSeat(); secondSeat.setId(10L); secondSeat.setAircraft(secondAircraft);
        when(bookingFlights.findById(11L)).thenReturn(Optional.of(f.bookingFlight));
        when(flightSegments.findById(13L)).thenReturn(Optional.of(secondSegment));
        when(flights.findByIdForUpdate(3L)).thenReturn(Optional.of(f.flight));
        when(bookings.findByIdForUpdate(5L)).thenReturn(Optional.of(f.booking));
        when(passengers.findById(8L)).thenReturn(Optional.of(f.passenger));
        when(aircraftSeats.findById(10L)).thenReturn(Optional.of(secondSeat));
        when(bookingSeats.existsByFlightSegment_IdAndAircraftSeat_Id(13L,10L)).thenReturn(false);
        when(bookingSeats.existsByBookingFlight_IdAndFlightSegment_IdAndPassenger_Id(11L,13L,8L)).thenReturn(false);
        when(bookingSeats.saveAndFlush(any(BookingSeat.class))).thenAnswer(invocation -> invocation.getArgument(0));

        BookingSeat assigned = service.reserveSeat(11L,13L,8L,10L,BigDecimal.ZERO);

        assertSame(secondSegment,assigned.getFlightSegment());
        assertSame(secondAircraft,assigned.getAircraftSeat().getAircraft());
        verify(bookingService).recalculateTotal(5L);
    }

    private static Fixture fixture() {
        Airline airline = new Airline(); airline.setId(1L);
        Aircraft aircraft = new Aircraft(); aircraft.setId(2L); aircraft.setAirline(airline);
        Flight flight = new Flight(); flight.setId(3L); flight.setAircraft(aircraft); flight.setStatus(FlightStatus.SCHEDULED); flight.setItineraryComplete(true); flight.setDepartureTime(LocalDateTime.now().plusDays(10));
        Booking booking = new Booking(); booking.setId(5L); booking.setStatus(BookingStatus.PENDING);
        BookingFlight bookingFlight = new BookingFlight(); bookingFlight.setId(11L); bookingFlight.setBooking(booking); bookingFlight.setFlight(flight);
        FlightSegment segment = new FlightSegment(); segment.setId(12L); segment.setFlight(flight); segment.setAircraft(aircraft);
        Passenger passenger = new Passenger(); passenger.setId(8L); passenger.setBooking(booking);
        AircraftSeat seat = new AircraftSeat(); seat.setId(9L); seat.setAircraft(aircraft);
        return new Fixture(flight, segment, booking, bookingFlight, passenger, seat);
    }
    private record Fixture(Flight flight, FlightSegment segment, Booking booking, BookingFlight bookingFlight, Passenger passenger, AircraftSeat seat) { }
}
