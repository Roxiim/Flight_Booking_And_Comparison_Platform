package com.flightplatform.backend.controller;
import com.flightplatform.backend.dto.*; import com.flightplatform.backend.service.*; import jakarta.validation.Valid; import lombok.RequiredArgsConstructor; import org.springframework.http.ResponseEntity; import org.springframework.web.bind.annotation.*; import java.util.List;
import com.flightplatform.backend.security.AuthorizationService;
@RestController @RequestMapping("/api/v1/bookings") @RequiredArgsConstructor public class BookingController {
 private final BookingService bookings; private final PassengerService passengers;
 private final AuthorizationService authorization;
 private final TicketQrService ticketQrService;
 @PostMapping public ResponseEntity<BookingDtos.SummaryResponse> create(@Valid @RequestBody BookingDtos.CreateRequest r){var d=DtoMapper.booking(bookings.createBooking(authorization.currentUserId(),r));return ResponseEntity.created(ControllerUris.location(d.id())).body(d);}
 @GetMapping("/{id}") public BookingDtos.DetailsResponse get(@PathVariable Long id){authorization.requireBookingAccess(id);return details(id);}
 @GetMapping("/by-reference/{reference}") public BookingDtos.DetailsResponse byReference(@PathVariable String reference){var booking=bookings.getByReference(reference);authorization.requireBookingAccess(booking.getId());return details(booking.getId());}
 @GetMapping("/history/{userId}") public List<BookingDtos.SummaryResponse> history(@PathVariable Long userId){authorization.requireUserAccess(userId);return bookings.getHistoryForUser(userId).stream().map(DtoMapper::booking).toList();}
 @GetMapping public List<BookingDtos.SummaryResponse> myBookings(){Long userId=authorization.currentUserId();return bookings.getHistoryForUser(userId).stream().map(DtoMapper::booking).toList();}
 @PostMapping("/{id}/cancel") public ResponseEntity<Void> cancel(@PathVariable Long id){authorization.requireBookingAccess(id);bookings.cancel(id);return ResponseEntity.noContent().build();}
 @PostMapping("/{id}/recalculate-total") public BookingDtos.SummaryResponse recalculate(@PathVariable Long id){authorization.requireBookingAccess(id);return DtoMapper.booking(bookings.recalculateTotal(id));}
 private BookingDtos.DetailsResponse details(Long id){var b=bookings.getById(id);var passengerRows=passengers.getByBooking(id);var bookingFlights=bookings.getFlightSegments(id);return new BookingDtos.DetailsResponse(DtoMapper.booking(b),passengerRows.stream().map(DtoMapper::passenger).toList(),bookingFlights.stream().map(DtoMapper::bookingFlight).toList(),bookings.getPayments(id).stream().map(DtoMapper::payment).toList(),ticketQrService.tickets(b,passengerRows,bookingFlights));}
}
