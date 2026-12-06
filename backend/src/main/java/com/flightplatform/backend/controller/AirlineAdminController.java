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

    /** A-08: server-side paging; departure = UPCOMING (default), PAST or ALL. */
    @GetMapping("/flights")
    public AirlineAdminDtos.FlightList flights(@RequestParam(required = false) String search,
                                               @RequestParam(required = false) String origin,
                                               @RequestParam(required = false) String destination,
                                               @RequestParam(required = false) LocalDate date,
                                               @RequestParam(required = false) FlightStatus status,
                                               @RequestParam(required = false) String departure,
                                               @RequestParam(defaultValue = "0") int page,
                                               @RequestParam(defaultValue = "20") int size,
                                               @RequestParam(defaultValue = "departureTime") String sortBy,
                                               @RequestParam(required = false) String direction) {
        return service.flights(search, origin, destination, date, status, departure, page, size, sortBy, direction);
    }

    /** A-08: lightweight flight picker (seat map, manifest). */
    @GetMapping("/flights/options")
    public List<AirlineAdminDtos.FlightOption> flightOptions(@RequestParam(required = false) String search,
                                                             @RequestParam(required = false) String departure,
                                                             @RequestParam(required = false) Long aircraftId,
                                                             @RequestParam(defaultValue = "50") int limit) {
        return service.flightOptions(search, departure, aircraftId, limit);
    }

    /** M-2: services attached to a flight. */
    @GetMapping("/flights/{id}/services")
    public List<com.flightplatform.backend.dto.ServiceDtos.Response> flightServices(@PathVariable Long id) {
        return service.flightServices(id);
    }

    /** A-08: pricing statistics. */
    @GetMapping("/pricing/summary")
    public AirlinePricingDtos.Summary pricingSummary() {
        return service.pricingSummary();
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

    @PostMapping("/flights/{id}/status")
    public FlightDtos.DetailsResponse changeStatus(@PathVariable Long id, @Valid @RequestBody AirlineAdminDtos.StatusRequest request) {
        return service.changeStatus(id, request.status());
    }

    @PutMapping("/flights/{id}/fare")
    public com.flightplatform.backend.dto.FlightFareDtos.Response saveFare(@PathVariable Long id,
            @Valid @RequestBody AirlinePricingDtos.FareRequest request) {
        return service.saveBaseFare(id, request);
    }

    @PutMapping("/flights/{flightId}/services/{serviceId}")
    public com.flightplatform.backend.dto.ServiceDtos.Response attachService(@PathVariable Long flightId, @PathVariable Long serviceId) {
        return service.attachService(flightId, serviceId);
    }

    @DeleteMapping("/flights/{flightId}/services/{serviceId}")
    public ResponseEntity<Void> detachService(@PathVariable Long flightId, @PathVariable Long serviceId) {
        service.detachService(flightId, serviceId);
        return ResponseEntity.noContent().build();
    }

    @DeleteMapping("/aircraft/{id}")
    public ResponseEntity<Void> deleteAircraft(@PathVariable Long id) {
        service.deleteAircraft(id);
        return ResponseEntity.noContent().build();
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

    /** A-08: add-on offers are read per flight. */
    @GetMapping("/flights/{flightId}/addon-prices")
    public List<AirlinePricingDtos.AddonPrice> addonPrices(@PathVariable Long flightId) {
        return service.addonPrices(flightId);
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
            @RequestParam(required = false) Boolean checkedIn,
            @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "25") int size,
            @RequestParam(defaultValue = "passenger") String sortBy,
            @RequestParam(defaultValue = "asc") String direction) {
        return service.passengerManifest(search, flightId, segmentId, departureDate, bookingStatus, checkedIn,
                page, size, sortBy, direction);
    }

    /** Check-in phase 4: the airline sets the departure gate of one of its own segments. */
    @PutMapping("/flights/{flightId}/segments/{segmentId}/gate")
    public AirlineAdminDtos.GateResponse setGate(@PathVariable Long flightId, @PathVariable Long segmentId,
            @RequestBody AirlineAdminDtos.GateRequest request) {
        return service.setGate(flightId, segmentId, request == null ? null : request.gate());
    }

    // A-11: no "produces" here, so errors are still written as JSON (403/404) instead of failing with 500.
    @GetMapping("/manifest/export")
    public ResponseEntity<byte[]> exportManifest(@RequestParam(required = false) String search,
            @RequestParam(required = false) Long flightId, @RequestParam(required = false) Long segmentId,
            @RequestParam(required = false) LocalDate departureDate,
            @RequestParam(required = false) BookingStatus bookingStatus,
            @RequestParam(required = false) Boolean checkedIn,
            @RequestParam(defaultValue = "passenger") String sortBy,
            @RequestParam(defaultValue = "asc") String direction) {
        byte[] csv = service.passengerManifestCsv(search, flightId, segmentId, departureDate, bookingStatus, checkedIn, sortBy, direction)
                .getBytes(java.nio.charset.StandardCharsets.UTF_8);
        return ResponseEntity.ok().contentType(MediaType.parseMediaType("text/csv; charset=UTF-8"))
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=airline-passenger-manifest.csv")
                .body(csv);
    }
}
