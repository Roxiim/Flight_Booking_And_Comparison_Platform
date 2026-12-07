package com.flightplatform.backend.controller;

import com.flightplatform.backend.dto.FlightDtos;
import com.flightplatform.backend.dto.PageResponse;
import com.flightplatform.backend.dto.PlatformAdminDtos;
import com.flightplatform.backend.entity.BookingStatus;
import com.flightplatform.backend.entity.FlightStatus;
import com.flightplatform.backend.service.FlightService;
import com.flightplatform.backend.service.PlatformAdminService;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/platform-admin")
@RequiredArgsConstructor
public class PlatformAdminController {
    private final PlatformAdminService service;
    private final FlightService flightService;
    private final com.flightplatform.backend.monitoring.SystemStatusService systemStatus;

    @GetMapping("/dashboard")
    public PlatformAdminDtos.Dashboard dashboard() { return service.dashboard(); }

    /** System status page: health, uptime, memory, database pool, HTTP requests and version (no configuration or secrets). */
    @GetMapping("/system-status")
    public com.flightplatform.backend.dto.SystemStatusDtos.SystemStatus systemStatus() { return systemStatus.status(); }

    @GetMapping("/flights")
    public PlatformAdminDtos.FlightList flights(@RequestParam(required = false) String search,
            @RequestParam(required = false) FlightStatus status, @RequestParam(required = false) Long airlineId,
            @RequestParam(required = false) String origin, @RequestParam(required = false) String destination,
            @RequestParam(required = false) String departure,
            @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "20") int size,
            @RequestParam(defaultValue = "departureTime") String sortBy,
            @RequestParam(defaultValue = "asc") String direction) {
        return new PlatformAdminDtos.FlightList(service.flights(search, status, airlineId, origin, destination, departure,
                pageRequest(page, size, sortBy, direction, "departureTime", "arrivalTime", "flightNumber")));
    }

    /** P-17: user directory with server-side search, role filter and paging. */
    @GetMapping("/users")
    public PageResponse<com.flightplatform.backend.dto.UserDtos.Response> users(@RequestParam(required = false) String search,
            @RequestParam(required = false) com.flightplatform.backend.entity.UserRole role,
            @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "20") int size,
            @RequestParam(defaultValue = "lastName") String sortBy, @RequestParam(defaultValue = "asc") String direction) {
        return service.users(search, role, pageRequest(page, size, sortBy, direction, "lastName", "email", "createdAt"));
    }

    @GetMapping("/flights/{id}")
    public FlightDtos.DetailsResponse flight(@PathVariable Long id) { return service.flight(id); }

    @PostMapping("/flights/{id}/cancel")
    public FlightDtos.DetailsResponse cancelFlight(@PathVariable Long id) {
        return com.flightplatform.backend.dto.DtoMapper.flightDetails(flightService.cancel(id));
    }

    @DeleteMapping("/flights/{id}")
    public org.springframework.http.ResponseEntity<Void> deleteFlight(@PathVariable Long id) {
        flightService.delete(id);
        return org.springframework.http.ResponseEntity.noContent().build();
    }

    @GetMapping("/bookings")
    public PageResponse<PlatformAdminDtos.BookingSummary> bookings(@RequestParam(required = false) String search,
            @RequestParam(required = false) BookingStatus status, @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size, @RequestParam(defaultValue = "createdAt") String sortBy,
            @RequestParam(defaultValue = "desc") String direction) {
        return service.bookings(search, status, pageRequest(page, size, sortBy, direction, "createdAt", "totalPrice", "bookingReference"));
    }

    @GetMapping("/bookings/{id}")
    public PlatformAdminDtos.BookingDetails booking(@PathVariable Long id) { return service.booking(id); }

    private static PageRequest pageRequest(int page, int size, String sortBy, String direction, String... allowed) {
        if (page < 0 || size < 1 || size > 100) throw new com.flightplatform.backend.exception.BusinessRuleException("Page must be non-negative and size must be between 1 and 100");
        String safeSort = java.util.Arrays.asList(allowed).contains(sortBy) ? sortBy : allowed[0];
        Sort.Direction sortDirection = "asc".equalsIgnoreCase(direction) ? Sort.Direction.ASC : Sort.Direction.DESC;
        return PageRequest.of(page, size, Sort.by(sortDirection, safeSort));
    }
}
