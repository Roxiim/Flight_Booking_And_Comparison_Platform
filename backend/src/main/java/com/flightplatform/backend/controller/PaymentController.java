package com.flightplatform.backend.controller;
import com.flightplatform.backend.dto.*; import com.flightplatform.backend.service.PaymentService; import com.flightplatform.backend.security.AuthorizationService; import jakarta.validation.Valid; import lombok.RequiredArgsConstructor; import org.springframework.http.ResponseEntity; import org.springframework.web.bind.annotation.*; import java.util.List;
@RestController @RequestMapping("/api/v1") @RequiredArgsConstructor public class PaymentController {
 private final PaymentService service; private final AuthorizationService authorization;
 private final com.flightplatform.backend.service.BookingService bookings;
 @GetMapping("/payments/{id}") public PaymentDtos.Response get(@PathVariable Long id){authorization.requirePaymentAccess(id);return DtoMapper.payment(service.getById(id));}
 @GetMapping("/bookings/{bookingId}/payments") public List<PaymentDtos.Response> getByBooking(@PathVariable Long bookingId){authorization.requireBookingAccess(bookingId);return service.getByBooking(bookingId).stream().map(DtoMapper::payment).toList();}
 @PostMapping("/bookings/{bookingId}/payments") public ResponseEntity<PaymentDtos.Response> create(@PathVariable Long bookingId,@Valid @RequestBody PaymentDtos.CreateRequest r){authorization.requireBookingWriteAccess(bookingId);var d=DtoMapper.payment(service.createPayment(bookingId,r.paymentMethod()));return ResponseEntity.created(ControllerUris.location(d.id())).body(d);}
 @PostMapping("/payments/{id}/simulate") public PaymentDtos.ProcessingResponse simulate(@PathVariable Long id,@Valid @RequestBody PaymentDtos.SimulationRequest request){authorization.requirePaymentWriteAccess(id);var payment=service.processSimulatedPayment(id,request.successful());return new PaymentDtos.ProcessingResponse(DtoMapper.payment(payment),bookings.summary(payment.getBooking()));}
}
