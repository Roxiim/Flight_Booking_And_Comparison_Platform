package com.flightplatform.backend.controller;

import com.flightplatform.backend.dto.*;
import com.flightplatform.backend.entity.CabinClass;
import com.flightplatform.backend.service.FlightService;
import com.flightplatform.backend.service.FlightFareService;
import com.flightplatform.backend.service.FlightSearchService;
import com.flightplatform.backend.security.AuthorizationService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import java.time.LocalDate;
import java.util.List;

@RestController @RequestMapping("/api/v1/flights") @RequiredArgsConstructor
public class FlightController {
 private final FlightService service; private final FlightFareService fares; private final AuthorizationService authorization;
 private final FlightSearchService searchService;
 @GetMapping({"", "/search"}) public FlightSearchDtos.SearchResponse search(@RequestParam String origin,
     @RequestParam String destination, @RequestParam LocalDate departureDate,
     @RequestParam(required=false) LocalDate returnDate, @RequestParam(defaultValue="1") int passengers,
     @RequestParam(required=false) CabinClass cabinClass, @RequestParam(required=false) java.math.BigDecimal minPrice,
     @RequestParam(required=false) java.math.BigDecimal maxPrice, @RequestParam(required=false) Long minDurationMinutes,
     @RequestParam(required=false) Long maxDurationMinutes, @RequestParam(required=false) Integer numberOfStops,
     @RequestParam(required=false) FlightSearchDtos.StopCategory stops, @RequestParam(required=false) Long airlineId,
     @RequestParam(required=false) FlightSearchDtos.TimeRange departureTimeRange,
     @RequestParam(required=false) FlightSearchDtos.TimeRange arrivalTimeRange,
     @RequestParam(required=false) Long maxLayoverMinutes, @RequestParam(required=false) Boolean baggageIncluded,
     @RequestParam(defaultValue="EARLIEST_DEPARTURE") FlightSearchDtos.SortBy sortBy,
     @RequestParam(defaultValue="0") int page, @RequestParam(defaultValue="20") int size) {
  var criteria = new FlightSearchDtos.Criteria(origin,destination,departureDate,returnDate,passengers,cabinClass,
      minPrice,maxPrice,minDurationMinutes,maxDurationMinutes,numberOfStops,stops,airlineId,departureTimeRange,
      arrivalTimeRange,maxLayoverMinutes,baggageIncluded,sortBy,page,size);
  return searchService.search(criteria);
 }
 @GetMapping("/calendar") public FlightCalendarDtos.CalendarResponse calendar(@RequestParam String origin,
     @RequestParam String destination, @RequestParam String month,
     @RequestParam(defaultValue="1") int passengers, @RequestParam(required=false) CabinClass cabinClass) {
  try { return searchService.calendar(origin,destination,java.time.YearMonth.parse(month),passengers,cabinClass); }
  catch (java.time.format.DateTimeParseException ex) { throw new com.flightplatform.backend.exception.BusinessRuleException("Month must use YYYY-MM format"); }
 }
 @GetMapping("/alternatives") public FlightCalendarDtos.AlternativesResponse alternatives(@RequestParam String origin,
     @RequestParam String destination, @RequestParam LocalDate departureDate,
     @RequestParam(defaultValue="1") int passengers, @RequestParam(required=false) CabinClass cabinClass,
     @RequestParam(defaultValue="7") int windowDays) {
  return searchService.alternatives(origin,destination,departureDate,passengers,cabinClass,windowDays);
 }
 @GetMapping("/{id}") public FlightSearchDtos.ItineraryResponse get(@PathVariable Long id,
      @RequestParam(defaultValue="1") int passengers, @RequestParam(required=false) CabinClass cabinClass) {
  return searchService.getBookableItinerary(id,passengers,cabinClass);
 }
 @GetMapping("/compare") public FlightSearchDtos.ComparisonResponse compare(@RequestParam List<Long> ids,
      @RequestParam(defaultValue="1") int passengers, @RequestParam(required=false) CabinClass cabinClass) {
  return searchService.compare(ids,passengers,cabinClass);
 }
 @GetMapping("/{id}/fares") public List<FlightFareDtos.Response> fares(@PathVariable Long id){return fares.getAvailableFareOptions(id).stream().map(DtoMapper::fare).toList();}
 @PostMapping public ResponseEntity<FlightDtos.DetailsResponse> create(@Valid @RequestBody FlightDtos.Request request){authorization.requireFlightRequestAccess(request);var saved=service.create(EntityMapper.flight(request));var value=DtoMapper.flightDetails(service.getById(saved.getId()));return ResponseEntity.created(ControllerUris.location(value.id())).body(value);}
 @PutMapping("/{id}") public FlightDtos.DetailsResponse update(@PathVariable Long id,@Valid @RequestBody FlightDtos.Request request){authorization.requireFlightAccess(id);authorization.requireFlightRequestAccess(request);service.update(id,EntityMapper.flight(request));return DtoMapper.flightDetails(service.getById(id));}
 @DeleteMapping("/{id}") public ResponseEntity<Void> delete(@PathVariable Long id){authorization.requireFlightAccess(id);service.delete(id);return ResponseEntity.noContent().build();}
}
