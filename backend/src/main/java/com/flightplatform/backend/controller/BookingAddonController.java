package com.flightplatform.backend.controller;
import com.flightplatform.backend.dto.*; import com.flightplatform.backend.service.BookingAddonService; import com.flightplatform.backend.security.AuthorizationService; import jakarta.validation.Valid; import lombok.RequiredArgsConstructor; import org.springframework.http.ResponseEntity; import org.springframework.web.bind.annotation.*; import java.util.List;
@RestController @RequestMapping("/api/v1") @RequiredArgsConstructor public class BookingAddonController {
 private final BookingAddonService service; private final AuthorizationService authorization;
 @GetMapping("/booking-flights/{id}/addons") public List<BookingAddonDtos.Response> get(@PathVariable Long id){authorization.requireBookingFlightAccess(id);return service.getByBookingFlight(id).stream().map(DtoMapper::bookingAddon).toList();}
 @PostMapping("/booking-flights/{id}/addons") public ResponseEntity<BookingAddonDtos.Response> add(@PathVariable Long id,@Valid @RequestBody BookingAddonDtos.Request r){authorization.requireBookingFlightWriteAccess(id);var d=DtoMapper.bookingAddon(service.add(id,r.addonId(),r.passengerId(),r.quantity()));return ResponseEntity.created(ControllerUris.location(d.id())).body(d);}
 @DeleteMapping("/bookings/{bookingId}/addons/{addonId}") public ResponseEntity<Void> remove(@PathVariable Long bookingId,@PathVariable Long addonId){authorization.requireBookingWriteAccess(bookingId);service.remove(bookingId,addonId);return ResponseEntity.noContent().build();}
}
