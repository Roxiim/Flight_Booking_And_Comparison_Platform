package com.flightplatform.backend.controller;

import com.flightplatform.backend.dto.AirlineDtos;
import com.flightplatform.backend.dto.DtoMapper;
import com.flightplatform.backend.dto.EntityMapper;
import com.flightplatform.backend.service.AirlineService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import java.util.List;

@RestController
@RequestMapping("/api/v1/airlines")
@RequiredArgsConstructor
public class AirlineController {
    private final AirlineService airlineService;

    @GetMapping public List<AirlineDtos.Response> getAll() { return airlineService.getAll().stream().map(DtoMapper::airline).toList(); }
    @GetMapping("/{id}") public AirlineDtos.Response getById(@PathVariable Long id) { return DtoMapper.airline(airlineService.getById(id)); }
    @GetMapping("/by-code/{code}") public AirlineDtos.Response getByCode(@PathVariable String code) { return DtoMapper.airline(airlineService.getByCode(code)); }
    @GetMapping("/search") public List<AirlineDtos.Response> search(@RequestParam String q) {
        return airlineService.search(q).stream().map(DtoMapper::airline).toList();
    }
    @PostMapping public ResponseEntity<AirlineDtos.Response> create(@Valid @RequestBody AirlineDtos.Request request) {
        AirlineDtos.Response response = DtoMapper.airline(airlineService.create(EntityMapper.airline(request)));
        return ResponseEntity.created(ControllerUris.location(response.id())).body(response);
    }
    @PutMapping("/{id}") public AirlineDtos.Response update(@PathVariable Long id, @Valid @RequestBody AirlineDtos.Request request) {
        return DtoMapper.airline(airlineService.update(id, EntityMapper.airline(request)));
    }
    @DeleteMapping("/{id}") public ResponseEntity<Void> delete(@PathVariable Long id) {
        airlineService.delete(id); return ResponseEntity.noContent().build();
    }
}
