package com.flightplatform.backend.controller;
import com.flightplatform.backend.dto.*; import com.flightplatform.backend.service.PassengerService; import com.flightplatform.backend.security.AuthorizationService; import jakarta.validation.Valid; import lombok.RequiredArgsConstructor; import org.springframework.http.ResponseEntity; import org.springframework.web.bind.annotation.*; import java.util.List;
@RestController @RequestMapping("/api/v1/bookings/{bookingId}/passengers") @RequiredArgsConstructor public class PassengerController {
 private final PassengerService service; private final AuthorizationService authorization;
 @GetMapping public List<PassengerDtos.Response> get(@PathVariable Long bookingId){authorization.requireBookingAccess(bookingId);return service.getByBooking(bookingId).stream().map(DtoMapper::passenger).toList();}
 @PostMapping public ResponseEntity<PassengerDtos.Response> create(@PathVariable Long bookingId,@Valid @RequestBody PassengerDtos.Request r){authorization.requireBookingWriteAccess(bookingId);var d=DtoMapper.passenger(service.create(bookingId,EntityMapper.passenger(r)));return ResponseEntity.created(ControllerUris.location(d.id())).body(d);}
 @PutMapping("/{id}") public PassengerDtos.Response update(@PathVariable Long bookingId,@PathVariable Long id,@Valid @RequestBody PassengerDtos.Request r){authorization.requireBookingWriteAccess(bookingId);return DtoMapper.passenger(service.update(bookingId,id,EntityMapper.passenger(r)));}
 @DeleteMapping("/{id}") public ResponseEntity<Void> delete(@PathVariable Long bookingId,@PathVariable Long id){authorization.requireBookingWriteAccess(bookingId);service.delete(bookingId,id);return ResponseEntity.noContent().build();}
}
