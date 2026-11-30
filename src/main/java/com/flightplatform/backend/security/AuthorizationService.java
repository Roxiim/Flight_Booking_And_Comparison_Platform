package com.flightplatform.backend.security;

import com.flightplatform.backend.dto.FlightDtos;
import com.flightplatform.backend.entity.Booking;
import com.flightplatform.backend.entity.BookingFlight;
import com.flightplatform.backend.entity.BookingSeat;
import com.flightplatform.backend.entity.Flight;
import com.flightplatform.backend.entity.FlightFare;
import com.flightplatform.backend.entity.Payment;
import com.flightplatform.backend.entity.Aircraft;
import com.flightplatform.backend.exception.ResourceNotFoundException;
import com.flightplatform.backend.repository.*;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.stereotype.Service;

import java.util.Objects;
import java.util.List;

/** Resource-level authorization for airline-owned data and customer bookings. */
@Service("authorizationService")
@RequiredArgsConstructor
public class AuthorizationService {
    private final FlightRepository flights;
    private final AircraftRepository aircraft;
    private final FlightFareRepository fares;
    private final FlightSegmentRepository segments;
    private final AircraftSeatRepository seats;
    private final BookingRepository bookings;
    private final BookingFlightRepository bookingFlights;
    private final BookingSeatRepository bookingSeats;
    private final PaymentRepository payments;

    public Long currentUserId() {
        Object id = currentJwt().getToken().getClaim("uid");
        if (id instanceof Number value) return value.longValue();
        throw new AccessDeniedException("Authenticated account has no user identifier");
    }

    public boolean isPlatformAdmin() { return hasRole("PLATFORM_ADMIN"); }

    public boolean isAirlineAdmin() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        return authentication instanceof JwtAuthenticationToken jwt && jwt.isAuthenticated()
                && jwt.getAuthorities().stream().anyMatch(authority -> authority.getAuthority().equals("ROLE_AIRLINE_ADMIN"));
    }

    public List<Aircraft> visibleAircraft(List<Aircraft> aircraftList) {
        if (!isAirlineAdmin()) return aircraftList;
        Long airlineId = currentAirlineId();
        return aircraftList.stream().filter(item -> Objects.equals(item.getAirline().getId(), airlineId)).toList();
    }

    public void requireAircraftReadAccess(Long aircraftId) {
        if (isAirlineAdmin()) requireAircraftAccess(aircraftId);
    }

    public void requireAirlineReadAccess(Long airlineId) {
        if (isAirlineAdmin()) requireAirlineAccess(airlineId);
    }

    public void requireUserAccess(Long userId) {
        if (!isPlatformAdmin() && (!hasRole("CUSTOMER") || !Objects.equals(currentUserId(), userId))) deny();
    }

    public void requireBookingAccess(Long bookingId) {
        Booking booking = bookings.findById(bookingId).orElseThrow(() -> new ResourceNotFoundException("Booking", bookingId));
        requireUserAccess(booking.getUser().getId());
    }

    public void requireBookingFlightAccess(Long bookingFlightId) {
        BookingFlight flight = bookingFlights.findById(bookingFlightId)
                .orElseThrow(() -> new ResourceNotFoundException("Booking flight", bookingFlightId));
        requireUserAccess(flight.getBooking().getUser().getId());
    }

    public void requireBookingSeatAccess(Long bookingSeatId) {
        BookingSeat seat = bookingSeats.findById(bookingSeatId)
                .orElseThrow(() -> new ResourceNotFoundException("Booking seat", bookingSeatId));
        requireUserAccess(seat.getBookingFlight().getBooking().getUser().getId());
    }

    public void requirePaymentAccess(Long paymentId) {
        Payment payment = payments.findById(paymentId).orElseThrow(() -> new ResourceNotFoundException("Payment", paymentId));
        requireUserAccess(payment.getBooking().getUser().getId());
    }

    public void requireAirlineAccess(Long airlineId) {
        if (isPlatformAdmin()) return;
        if (!hasRole("AIRLINE_ADMIN") || !Objects.equals(currentAirlineId(), airlineId)) deny();
    }

    public void requireFlightAccess(Long flightId) {
        Flight flight = flights.findById(flightId).orElseThrow(() -> new ResourceNotFoundException("Flight", flightId));
        requireAirlineAccess(flight.getAirline().getId());
    }

    public void requireFlightRequestAccess(FlightDtos.Request request) {
        if (isPlatformAdmin()) return;
        Long airlineId = currentAirlineId();
        if (!hasRole("AIRLINE_ADMIN")) deny();
        if (request.segments() != null && !request.segments().isEmpty()) {
            if (request.segments().stream().anyMatch(segment -> !Objects.equals(segment.airlineId(), airlineId))) deny();
        } else if (!Objects.equals(request.airlineId(), airlineId)) {
            deny();
        }
    }

    public void requireAircraftAccess(Long aircraftId) {
        var value = aircraft.findById(aircraftId).orElseThrow(() -> new ResourceNotFoundException("Aircraft", aircraftId));
        requireAirlineAccess(value.getAirline().getId());
    }

    public void requireAircraftRequestAccess(Long airlineId) { requireAirlineAccess(airlineId); }

    public void requireFareAccess(Long fareId) {
        FlightFare fare = fares.findById(fareId).orElseThrow(() -> new ResourceNotFoundException("Flight fare", fareId));
        requireAirlineAccess(fare.getFlight().getAirline().getId());
    }

    public void requireFlightSegmentAccess(Long segmentId) {
        var segment = segments.findById(segmentId).orElseThrow(() -> new ResourceNotFoundException("Flight segment", segmentId));
        requireAirlineAccess(segment.getAirline().getId());
    }

    public void requireSeatAccess(Long seatId) {
        var seat = seats.findById(seatId).orElseThrow(() -> new ResourceNotFoundException("Aircraft seat", seatId));
        requireAirlineAccess(seat.getAircraft().getAirline().getId());
    }

    public Long currentAirlineId() {
        if (!isAirlineAdmin()) deny();
        Object id = currentJwt().getToken().getClaim("airlineId");
        if (id instanceof Number value && value.longValue() > 0) return value.longValue();
        deny();
        return null;
    }

    private boolean hasRole(String role) {
        return currentJwt().getAuthorities().stream().anyMatch(authority -> authority.getAuthority().equals("ROLE_" + role));
    }

    private JwtAuthenticationToken currentJwt() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication instanceof JwtAuthenticationToken jwt && jwt.isAuthenticated()) return jwt;
        throw new AccessDeniedException("Authentication is required");
    }

    private static void deny() { throw new AccessDeniedException("You are not authorized to access this resource"); }
}
