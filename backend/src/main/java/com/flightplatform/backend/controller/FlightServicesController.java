package com.flightplatform.backend.controller;
import com.flightplatform.backend.dto.*; import com.flightplatform.backend.service.FlightServiceAssociationService; import com.flightplatform.backend.security.AuthorizationService; import lombok.RequiredArgsConstructor; import org.springframework.http.ResponseEntity; import org.springframework.web.bind.annotation.*; import java.util.List;
@RestController @RequestMapping("/api/v1/flights/{flightId}/services") @RequiredArgsConstructor public class FlightServicesController {
 private final FlightServiceAssociationService service; private final AuthorizationService authorization;
 @GetMapping public List<ServiceDtos.Response> get(@PathVariable Long flightId){return service.getServicesForFlight(flightId).stream().map(DtoMapper::service).toList();}
 @PutMapping("/{serviceId}") public ServiceDtos.Response associate(@PathVariable Long flightId,@PathVariable Long serviceId){authorization.requireFlightAccess(flightId);var association=authorization.isAirlineAdmin()?service.associateForAirline(flightId,serviceId,authorization.currentAirlineId()):service.associate(flightId,serviceId);return DtoMapper.service(association.getService());}
 @DeleteMapping("/{serviceId}") public ResponseEntity<Void> remove(@PathVariable Long flightId,@PathVariable Long serviceId){authorization.requireFlightAccess(flightId);service.remove(flightId,serviceId);return ResponseEntity.noContent().build();}
}
