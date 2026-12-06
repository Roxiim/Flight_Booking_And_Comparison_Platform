package com.flightplatform.backend.controller;
import com.flightplatform.backend.dto.*; import com.flightplatform.backend.service.FlightFareService; import com.flightplatform.backend.security.AuthorizationService; import jakarta.validation.Valid; import lombok.RequiredArgsConstructor; import org.springframework.http.ResponseEntity; import org.springframework.web.bind.annotation.*;
@RestController @RequestMapping("/api/v1") @RequiredArgsConstructor public class FlightFareController {
 private final FlightFareService service; private final AuthorizationService authorization;
 @PostMapping("/flights/{flightId}/fares") public ResponseEntity<FlightFareDtos.Response> create(@PathVariable Long flightId,@Valid @RequestBody FlightFareDtos.Request request){authorization.requireFlightAccess(flightId);var d=DtoMapper.fare(service.create(flightId,EntityMapper.fare(request)));return ResponseEntity.created(ControllerUris.location(d.id())).body(d);}
 @GetMapping("/flight-fares/{id}") public FlightFareDtos.Response get(@PathVariable Long id){return DtoMapper.fare(service.getById(id));}
 @PutMapping("/flight-fares/{id}") public FlightFareDtos.Response update(@PathVariable Long id,@Valid @RequestBody FlightFareDtos.Request request){authorization.requireFareAccess(id);return DtoMapper.fare(service.update(id,EntityMapper.fare(request)));}
 @DeleteMapping("/flight-fares/{id}") public ResponseEntity<Void> delete(@PathVariable Long id){authorization.requireFareAccess(id);service.delete(id);return ResponseEntity.noContent().build();}
}
