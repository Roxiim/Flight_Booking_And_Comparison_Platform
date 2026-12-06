package com.flightplatform.backend.controller;

import com.flightplatform.backend.dto.PageResponse;
import com.flightplatform.backend.dto.ScheduleDtos;
import com.flightplatform.backend.service.FlightScheduleService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

/** M-3 (D12): the airline admin's recurring schedules. The airline comes from the token; there is no delete. */
@RestController
@RequestMapping("/api/v1/airline-admin/schedules")
@RequiredArgsConstructor
public class AirlineScheduleController {
    private final FlightScheduleService service;

    @GetMapping
    public PageResponse<ScheduleDtos.Response> list(@RequestParam(required = false) Boolean active,
                                                    @RequestParam(required = false) String search,
                                                    @RequestParam(defaultValue = "0") int page,
                                                    @RequestParam(defaultValue = "20") int size) {
        return service.list(active, search, page, size);
    }

    @GetMapping("/{id}")
    public ScheduleDtos.Detail detail(@PathVariable Long id) {
        return service.detail(id);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public ScheduleDtos.Result create(@Valid @RequestBody ScheduleDtos.Request request) {
        return service.create(request);
    }

    @PutMapping("/{id}")
    public ScheduleDtos.Result update(@PathVariable Long id, @Valid @RequestBody ScheduleDtos.Request request) {
        return service.update(id, request);
    }

    @PostMapping("/{id}/deactivate")
    public ScheduleDtos.Result deactivate(@PathVariable Long id) {
        return service.deactivate(id);
    }

    @PostMapping("/{id}/activate")
    public ScheduleDtos.Result activate(@PathVariable Long id) {
        return service.activate(id);
    }

    /** Impact of saving, activating or deactivating, computed on the server; nothing is written. */
    @PostMapping("/preview")
    public ScheduleDtos.Impact preview(@Valid @RequestBody ScheduleDtos.PreviewRequest request) {
        return service.preview(request);
    }
}
