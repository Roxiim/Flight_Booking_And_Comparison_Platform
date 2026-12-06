package com.flightplatform.backend.controller;

import com.flightplatform.backend.dto.AircraftDtos;
import com.flightplatform.backend.dto.DtoMapper;
import com.flightplatform.backend.dto.EntityMapper;
import com.flightplatform.backend.service.AircraftService;
import com.flightplatform.backend.security.AuthorizationService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import java.util.List;

@RestController
@RequestMapping("/api/v1/aircraft")
@RequiredArgsConstructor
public class AircraftController {
    private final AircraftService aircraftService;
    private final AuthorizationService authorization;

    @GetMapping public List<AircraftDtos.Response> getAll() { return authorization.visibleAircraft(aircraftService.getAll()).stream().map(DtoMapper::aircraft).toList(); }
    @GetMapping("/{id}") public AircraftDtos.Response getById(@PathVariable Long id) { authorization.requireAircraftReadAccess(id); return DtoMapper.aircraft(aircraftService.getById(id)); }
    @GetMapping("/by-airline/{airlineId}") public List<AircraftDtos.Response> getByAirline(@PathVariable Long airlineId) {
        authorization.requireAirlineReadAccess(airlineId);
        return aircraftService.getByAirline(airlineId).stream().map(DtoMapper::aircraft).toList();
    }
    @PostMapping public ResponseEntity<AircraftDtos.Response> create(@Valid @RequestBody AircraftDtos.Request request) {
        authorization.requireAircraftRequestAccess(request.airlineId());
        AircraftDtos.Response response = DtoMapper.aircraft(aircraftService.create(EntityMapper.aircraft(request)));
        return ResponseEntity.created(ControllerUris.location(response.id())).body(response);
    }
    @PutMapping("/{id}") public AircraftDtos.Response update(@PathVariable Long id, @Valid @RequestBody AircraftDtos.Request request) {
        authorization.requireAircraftAccess(id);
        authorization.requireAircraftRequestAccess(request.airlineId());
        return DtoMapper.aircraft(aircraftService.update(id, EntityMapper.aircraft(request)));
    }
    @DeleteMapping("/{id}") public ResponseEntity<Void> delete(@PathVariable Long id) {
        authorization.requireAircraftAccess(id);
        aircraftService.delete(id); return ResponseEntity.noContent().build();
    }
}
