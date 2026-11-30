package com.flightplatform.backend.controller;

import com.flightplatform.backend.dto.AircraftSeatDtos;
import com.flightplatform.backend.dto.DtoMapper;
import com.flightplatform.backend.dto.EntityMapper;
import com.flightplatform.backend.service.AircraftSeatService;
import com.flightplatform.backend.security.AuthorizationService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import java.util.List;

@RestController
@RequestMapping("/api/v1")
@RequiredArgsConstructor
public class AircraftSeatController {
    private final AircraftSeatService aircraftSeatService;
    private final AuthorizationService authorization;

    @GetMapping("/aircraft/{aircraftId}/seats") public List<AircraftSeatDtos.Response> getByAircraft(@PathVariable Long aircraftId) {
        authorization.requireAircraftReadAccess(aircraftId);
        return aircraftSeatService.getByAircraft(aircraftId).stream().map(DtoMapper::aircraftSeat).toList();
    }
    @GetMapping("/flights/{flightId}/available-seats") public List<AircraftSeatDtos.Response> getAvailableForFlight(@PathVariable Long flightId) {
        return aircraftSeatService.getAvailableForFlight(flightId).stream().map(DtoMapper::aircraftSeat).toList();
    }
    @GetMapping("/flight-segments/{segmentId}/available-seats") public List<AircraftSeatDtos.Response> getAvailableForSegment(@PathVariable Long segmentId) {
        return aircraftSeatService.getAvailableForSegment(segmentId).stream().map(DtoMapper::aircraftSeat).toList();
    }
    @PostMapping("/aircraft/{aircraftId}/seats") public ResponseEntity<AircraftSeatDtos.Response> addSeat(
            @PathVariable Long aircraftId, @Valid @RequestBody AircraftSeatDtos.Request request) {
        authorization.requireAircraftAccess(aircraftId);
        AircraftSeatDtos.Response response = DtoMapper.aircraftSeat(aircraftSeatService.addSeat(aircraftId, EntityMapper.aircraftSeat(request)));
        return ResponseEntity.created(ControllerUris.location(response.id())).body(response);
    }
    @DeleteMapping("/aircraft-seats/{seatId}") public ResponseEntity<Void> removeSeat(@PathVariable Long seatId) {
        authorization.requireSeatAccess(seatId);
        aircraftSeatService.removeSeat(seatId); return ResponseEntity.noContent().build();
    }
}
