package com.flightplatform.backend.controller;

import com.flightplatform.backend.dto.AirportDtos;
import com.flightplatform.backend.dto.DtoMapper;
import com.flightplatform.backend.dto.EntityMapper;
import com.flightplatform.backend.service.AirportService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import java.util.List;

@RestController
@RequestMapping("/api/v1/airports")
@RequiredArgsConstructor
public class AirportController {
    private final AirportService airportService;

    @GetMapping public List<AirportDtos.Response> getAll() { return airportService.getAll().stream().map(DtoMapper::airport).toList(); }
    @GetMapping("/{iataCode}") public AirportDtos.Response getByCode(@PathVariable String iataCode) { return DtoMapper.airport(airportService.getByIataCode(iataCode)); }
    @GetMapping("/search") public List<AirportDtos.Response> search(@RequestParam String q) {
        return airportService.search(q).stream().map(DtoMapper::airport).toList();
    }
    @PostMapping public ResponseEntity<AirportDtos.Response> create(@Valid @RequestBody AirportDtos.Request request) {
        AirportDtos.Response response = DtoMapper.airport(airportService.create(EntityMapper.airport(request)));
        return ResponseEntity.created(ControllerUris.location(response.id())).body(response);
    }
    @PutMapping("/{id}") public AirportDtos.Response update(@PathVariable Long id, @Valid @RequestBody AirportDtos.Request request) {
        return DtoMapper.airport(airportService.update(id, EntityMapper.airport(request)));
    }
}
