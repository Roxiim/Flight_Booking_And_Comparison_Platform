package com.flightplatform.backend.controller;
import com.flightplatform.backend.dto.*; import com.flightplatform.backend.service.ServiceService; import jakarta.validation.Valid; import lombok.RequiredArgsConstructor; import org.springframework.http.ResponseEntity; import org.springframework.web.bind.annotation.*; import java.util.List;
@RestController @RequestMapping("/api/v1/services") @RequiredArgsConstructor public class CatalogServiceController {
 private final ServiceService service;
 @GetMapping public List<ServiceDtos.Response> all(){return service.getGlobalServices().stream().map(DtoMapper::service).toList();}
 @GetMapping("/{id}") public ServiceDtos.Response get(@PathVariable Long id){var value=service.getById(id);if(value.getAirline()!=null)throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.NOT_FOUND);return DtoMapper.service(value);}
 @PostMapping public ResponseEntity<ServiceDtos.Response> create(@Valid @RequestBody ServiceDtos.Request r){var d=DtoMapper.service(service.create(EntityMapper.service(r)));return ResponseEntity.created(ControllerUris.location(d.id())).body(d);}
 @PutMapping("/{id}") public ServiceDtos.Response update(@PathVariable Long id,@Valid @RequestBody ServiceDtos.Request r){return DtoMapper.service(service.update(id,EntityMapper.service(r)));}
 @DeleteMapping("/{id}") public ResponseEntity<Void> delete(@PathVariable Long id){service.delete(id);return ResponseEntity.noContent().build();}
}
