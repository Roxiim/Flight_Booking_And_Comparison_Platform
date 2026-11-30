package com.flightplatform.backend.controller;

import com.flightplatform.backend.dto.AirlineAdminDtos;
import com.flightplatform.backend.dto.AirlinePricingDtos;
import com.flightplatform.backend.dto.FlightDtos;
import com.flightplatform.backend.entity.FlightStatus;
import com.flightplatform.backend.entity.AircraftSeat;
import com.flightplatform.backend.entity.BookingStatus;
import com.flightplatform.backend.entity.PaymentStatus;
import com.flightplatform.backend.dto.AirlineBookingDtos;
import com.flightplatform.backend.dto.AircraftSeatDtos;
import com.flightplatform.backend.dto.FlightAddonPriceDtos;
import com.flightplatform.backend.dto.DtoMapper;
import com.flightplatform.backend.service.AirlineAdminService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import java.time.LocalDate;
import java.util.List;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;

@RestController
@RequestMapping("/api/v1/airline-admin")
@RequiredArgsConstructor
public class AirlineAdminController {
    private final AirlineAdminService service;

    @GetMapping("/dashboard")
    public AirlineAdminDtos.Dashboard dashboard() {
        return service.dashboard();
    }

    @GetMapping("/flights")
    public AirlineAdminDtos.FlightList flights(@RequestParam(required = false) String search,
                                               @RequestParam(required = false) String origin,
                                               @RequestParam(required = false) String destination,
                                               @RequestParam(required = false) LocalDate date,
                                               @RequestParam(required = false) FlightStatus status) {
        List<FlightDtos.DetailsResponse> result = service.flights(search, origin, destination, date, status);
        return new AirlineAdminDtos.FlightList(result);
    }

    @GetMapping("/flights/{id}")
    public FlightDtos.DetailsResponse flight(@PathVariable Long id) {
        return service.flight(id);
    }

    @PostMapping("/flights")
    public ResponseEntity<FlightDtos.DetailsResponse> create(@Valid @RequestBody AirlineAdminDtos.FlightRequest request) {
        FlightDtos.DetailsResponse response = service.create(request);
        return ResponseEntity.created(ControllerUris.location(response.id())).body(response);
    }

    @PutMapping("/flights/{id}")
    public FlightDtos.DetailsResponse update(@PathVariable Long id,
                                             @Valid @RequestBody AirlineAdminDtos.FlightRequest request) {
        return service.update(id, request);
    }

    @PostMapping("/flights/{id}/cancel")
    public FlightDtos.DetailsResponse cancel(@PathVariable Long id) {
        return service.cancel(id);
    }

    @DeleteMapping("/flights/{id}")
    public ResponseEntity<Void> delete(@PathVariable Long id) {
        service.delete(id);
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/aircraft")
    public AirlineAdminDtos.AircraftList aircraft(@RequestParam(required = false) String search,
                                                   @RequestParam(required = false) String model) {
        return service.aircraft(search, model);
    }

    @GetMapping("/aircraft/{id}")
    public AirlineAdminDtos.AircraftDetails aircraftDetails(@PathVariable Long id) {
        return service.aircraftDetails(id);
    }

    @PostMapping("/aircraft")
    public ResponseEntity<AirlineAdminDtos.AircraftDetails> createAircraft(
            @Valid @RequestBody AirlineAdminDtos.AircraftRequest request) {
        AirlineAdminDtos.AircraftDetails response = service.createAircraft(request);
        return ResponseEntity.created(ControllerUris.location(response.aircraft().id())).body(response);
    }

    @PutMapping("/aircraft/{id}")
    public AirlineAdminDtos.AircraftDetails updateAircraft(@PathVariable Long id,
            @Valid @RequestBody AirlineAdminDtos.AircraftRequest request) {
        return service.updateAircraft(id, request);
    }

    @PostMapping("/aircraft/{aircraftId}/seats")
    public ResponseEntity<AircraftSeatDtos.Response> addSeat(@PathVariable Long aircraftId,
            @Valid @RequestBody AirlineAdminDtos.SeatRequest request) {
        AircraftSeat seat = service.addAircraftSeat(aircraftId, request);
        AircraftSeatDtos.Response response = DtoMapper.aircraftSeat(seat);
        return ResponseEntity.created(ControllerUris.location(response.id())).body(response);
    }

    @PutMapping("/aircraft/{aircraftId}/seats/{seatId}")
    public AircraftSeatDtos.Response updateSeat(@PathVariable Long aircraftId, @PathVariable Long seatId,
            @Valid @RequestBody AirlineAdminDtos.SeatRequest request) {
        return DtoMapper.aircraftSeat(service.updateAircraftSeat(aircraftId, seatId, request));
    }

    @DeleteMapping("/aircraft/{aircraftId}/seats/{seatId}")
    public ResponseEntity<Void> removeSeat(@PathVariable Long aircraftId, @PathVariable Long seatId) {
        service.removeAircraftSeat(aircraftId, seatId);
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/flights/{flightId}/segments/{segmentId}/seats")
    public AirlineAdminDtos.FlightSeatConfiguration flightSeats(@PathVariable Long flightId,
                                                                 @PathVariable Long segmentId) {
        return service.flightSeatConfiguration(flightId, segmentId);
    }

    @GetMapping("/addon-prices")
    public List<AirlinePricingDtos.AddonPrice> addonPrices() {
        return service.addonPrices();
    }

    @PostMapping("/flights/{flightId}/addon-prices")
    public ResponseEntity<FlightAddonPriceDtos.Response> createAddonPrice(@PathVariable Long flightId,
            @Valid @RequestBody AirlinePricingDtos.AddonPriceRequest request) {
        FlightAddonPriceDtos.Response response = service.createAddonPrice(flightId, request);
        return ResponseEntity.ok(response);
    }

    @PutMapping("/flights/{flightId}/addon-prices/{addonId}")
    public FlightAddonPriceDtos.Response updateAddonPrice(@PathVariable Long flightId, @PathVariable Long addonId,
            @Valid @RequestBody AirlinePricingDtos.AddonPriceRequest request) {
        return service.updateAddonPrice(flightId, addonId, request);
    }

    @DeleteMapping("/flights/{flightId}/addon-prices/{addonId}")
    public ResponseEntity<Void> removeAddonPrice(@PathVariable Long flightId, @PathVariable Long addonId) {
        service.removeAddonPrice(flightId, addonId);
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/bookings")
    public AirlineBookingDtos.BookingsResponse bookings(@RequestParam(required = false) String search,
            @RequestParam(required = false) String flightNumber, @RequestParam(required = false) String origin,
            @RequestParam(required = false) String destination, @RequestParam(required = false) LocalDate departureDate,
            @RequestParam(required = false) BookingStatus bookingStatus,
            @RequestParam(required = false) PaymentStatus paymentStatus,
            @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "20") int size,
            @RequestParam(defaultValue = "bookingDate") String sortBy,
            @RequestParam(defaultValue = "desc") String direction) {
        return service.bookings(search, flightNumber, origin, destination, departureDate, bookingStatus,
                paymentStatus, page, size, sortBy, direction);
    }

    @GetMapping("/bookings/{id}")
    public AirlineBookingDtos.BookingDetails booking(@PathVariable Long id) {
        return service.bookingDetails(id);
    }

    @GetMapping("/manifest")
    public AirlineBookingDtos.PassengerManifest manifest(@RequestParam(required = false) String search,
            @RequestParam(required = false) Long flightId, @RequestParam(required = false) Long segmentId,
            @RequestParam(required = false) LocalDate departureDate,
            @RequestParam(required = false) BookingStatus bookingStatus,
            @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "25") int size,
            @RequestParam(defaultValue = "passenger") String sortBy,
            @RequestParam(defaultValue = "asc") String direction) {
        return service.passengerManifest(search, flightId, segmentId, departureDate, bookingStatus,
                page, size, sortBy, direction);
    }

    @GetMapping(value = "/manifest/export", produces = "text/csv")
    public ResponseEntity<byte[]> exportManifest(@RequestParam(required = false) String search,
            @RequestParam(required = false) Long flightId, @RequestParam(required = false) Long segmentId,
            @RequestParam(required = false) LocalDate departureDate,
            @RequestParam(required = false) BookingStatus bookingStatus,
            @RequestParam(defaultValue = "passenger") String sortBy,
            @RequestParam(defaultValue = "asc") String direction) {
        byte[] csv = service.passengerManifestCsv(search, flightId, segmentId, departureDate, bookingStatus, sortBy, direction)
                .getBytes(java.nio.charset.StandardCharsets.UTF_8);
        return ResponseEntity.ok().contentType(MediaType.parseMediaType("text/csv; charset=UTF-8"))
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=airline-passenger-manifest.csv")
                .body(csv);
    }
}
