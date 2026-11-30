package com.flightplatform.backend.controller;
import com.flightplatform.backend.dto.*; import com.flightplatform.backend.service.AddonService; import jakarta.validation.Valid; import lombok.RequiredArgsConstructor; import org.springframework.http.ResponseEntity; import org.springframework.web.bind.annotation.*; import java.util.List;
@RestController @RequestMapping("/api/v1/addons") @RequiredArgsConstructor public class AddonController {
 private final AddonService service;
 @GetMapping public List<AddonDtos.Response> get(){return service.getAvailableAddons().stream().map(DtoMapper::addon).toList();}
 @GetMapping("/{id}") public AddonDtos.Response get(@PathVariable Long id){return DtoMapper.addon(service.getById(id));}
 @PostMapping public ResponseEntity<AddonDtos.Response> create(@Valid @RequestBody AddonDtos.Request r){var d=DtoMapper.addon(service.create(EntityMapper.addon(r)));return ResponseEntity.created(ControllerUris.location(d.id())).body(d);}
 @PutMapping("/{id}") public AddonDtos.Response update(@PathVariable Long id,@Valid @RequestBody AddonDtos.Request r){return DtoMapper.addon(service.update(id,EntityMapper.addon(r)));}
 @DeleteMapping("/{id}") public ResponseEntity<Void> delete(@PathVariable Long id){service.delete(id);return ResponseEntity.noContent().build();}
}
