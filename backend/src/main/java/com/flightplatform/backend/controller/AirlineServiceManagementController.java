package com.flightplatform.backend.controller;

import com.flightplatform.backend.dto.DtoMapper;
import com.flightplatform.backend.dto.EntityMapper;
import com.flightplatform.backend.dto.ServiceDtos;
import com.flightplatform.backend.security.AuthorizationService;
import com.flightplatform.backend.service.ServiceService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/airline-admin/services")
@RequiredArgsConstructor
public class AirlineServiceManagementController {
    private final ServiceService services;
    private final AuthorizationService authorization;
    private final com.flightplatform.backend.service.FlightServiceAssociationService associations;

    @GetMapping
    public ServiceDtos.AirlineCatalog catalog() {
        Long airlineId = authorization.currentAirlineId();
        return new ServiceDtos.AirlineCatalog(
                services.getGlobalServices().stream().map(DtoMapper::service).toList(),
                services.getAirlineServices(airlineId).stream().map(DtoMapper::service).toList());
    }

    @PostMapping
    public ResponseEntity<ServiceDtos.Response> create(@Valid @RequestBody ServiceDtos.Request request) {
        var result = DtoMapper.service(services.createForAirline(authorization.currentAirlineId(), EntityMapper.service(request)));
        return ResponseEntity.created(ControllerUris.location(result.id())).body(result);
    }

    @PutMapping("/{serviceId}")
    public ServiceDtos.Response update(@PathVariable Long serviceId, @Valid @RequestBody ServiceDtos.Request request) {
        return DtoMapper.service(services.updateForAirline(authorization.currentAirlineId(), serviceId, EntityMapper.service(request)));
    }

    /** M-2: attach an own service to every upcoming flight of the airline. */
    @PostMapping("/{serviceId}/flights/upcoming")
    public com.flightplatform.backend.dto.AirlineAdminDtos.BulkResult attachToUpcoming(@PathVariable Long serviceId) {
        return new com.flightplatform.backend.dto.AirlineAdminDtos.BulkResult(
                associations.attachOwnServiceToUpcomingFlights(serviceId, authorization.currentAirlineId()));
    }

    /** M-2: remove an own service from all flights. */
    @DeleteMapping("/{serviceId}/flights")
    public com.flightplatform.backend.dto.AirlineAdminDtos.BulkResult detachFromAll(@PathVariable Long serviceId) {
        return new com.flightplatform.backend.dto.AirlineAdminDtos.BulkResult(
                associations.detachOwnServiceFromAllFlights(serviceId, authorization.currentAirlineId()));
    }

    @DeleteMapping("/{serviceId}")
    public ResponseEntity<Void> delete(@PathVariable Long serviceId) {
        services.deleteForAirline(authorization.currentAirlineId(), serviceId);
        return ResponseEntity.noContent().build();
    }
}
