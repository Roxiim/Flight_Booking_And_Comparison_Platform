package com.flightplatform.backend.service;

import com.flightplatform.backend.entity.*;
import org.junit.jupiter.api.Test;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;

class TicketQrServiceTest {
    private final TicketQrService service = new TicketQrService();

    @Test void confirmedBookingGetsOneMinimalDemoQrPerPassengerAndSegment() {
        Booking booking = booking(BookingStatus.CONFIRMED);
        Passenger passenger = passenger(3L);
        FlightSegment segment = segment(4L);
        BookingFlight bookingFlight = new BookingFlight();
        Flight flight = new Flight();
        flight.setSegments(List.of(segment));
        bookingFlight.setFlight(flight);
        var tickets = service.tickets(booking, List.of(passenger), List.of(bookingFlight));
        assertEquals(1, tickets.size());
        assertEquals("VALID", tickets.getFirst().status());
        assertEquals(4L, tickets.getFirst().flightSegmentId());
        assertTrue(tickets.getFirst().qrImageDataUri().startsWith("data:image/png;base64,"));
        assertEquals(tickets.getFirst().qrImageDataUri(), service.tickets(booking, List.of(passenger), List.of(bookingFlight)).getFirst().qrImageDataUri());
    }

    @Test void pendingBookingsHaveNoQrAndCancelledTicketsAreVoidWithoutQr() {
        Passenger passenger = passenger(3L);
        FlightSegment segment = segment(4L);
        Flight flight = new Flight(); flight.setSegments(List.of(segment));
        BookingFlight bookingFlight = new BookingFlight(); bookingFlight.setFlight(flight);
        assertTrue(service.tickets(booking(BookingStatus.PENDING), List.of(passenger), List.of(bookingFlight)).isEmpty());
        var cancelled = service.tickets(booking(BookingStatus.CANCELLED), List.of(passenger), List.of(bookingFlight));
        assertEquals("VOID", cancelled.getFirst().status());
        assertNull(cancelled.getFirst().qrImageDataUri());
    }

    private static Booking booking(BookingStatus status) { Booking b=new Booking(); b.setStatus(status); b.setBookingReference("DEMO123"); return b; }
    private static Passenger passenger(Long id) { Passenger p=new Passenger(); p.setId(id); p.setFirstName("Demo"); p.setLastName("Traveler"); return p; }
    private static FlightSegment segment(Long id) { FlightSegment s=new FlightSegment(); s.setId(id); s.setFlightNumber("DEMO1"); return s; }
}
