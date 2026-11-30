package com.flightplatform.backend.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.util.List;

public final class ServiceDtos {
    private ServiceDtos() { }
    public record Request(@NotBlank @Size(max = 100) String name, @Size(max = 255) String description) { }
    public record Response(Long id, String name, String description) { }
    public record AirlineCatalog(List<Response> sharedServices, List<Response> airlineServices) { }
}
