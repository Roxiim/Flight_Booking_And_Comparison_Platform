package com.flightplatform.backend.service;

import com.flightplatform.backend.entity.Service;
import com.flightplatform.backend.entity.Airline;
import com.flightplatform.backend.repository.AirlineRepository;
import com.flightplatform.backend.exception.DuplicateResourceException;
import com.flightplatform.backend.repository.FlightServiceRepository;
import com.flightplatform.backend.repository.ServiceRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import java.util.Optional;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class ServiceServiceTest {
    @Mock ServiceRepository services;
    @Mock FlightServiceRepository associations;
    @Mock AirlineRepository airlines;
    @InjectMocks ServiceService service;

    @Test void rejectsDuplicateServiceName() {
        when(services.existsByAirlineIsNullAndNameIgnoreCase("Wifi")).thenReturn(true);
        Service duplicate = new Service(); duplicate.setName("Wifi");
        assertThrows(DuplicateResourceException.class, () -> service.create(duplicate));
        verify(services, never()).save(any());
    }

    @Test void permitsSameServiceNameForDifferentAirlines() {
        Airline airline = new Airline(); airline.setId(7L);
        when(services.existsByAirline_IdAndNameIgnoreCase(7L, "Onboard Wi-Fi")).thenReturn(false);
        when(airlines.findById(7L)).thenReturn(Optional.of(airline));
        when(services.save(any())).thenAnswer(invocation -> invocation.getArgument(0));
        Service input = new Service(); input.setName(" Onboard Wi-Fi "); input.setDescription("Connectivity");
        Service saved = service.createForAirline(7L, input);
        assertEquals("Onboard Wi-Fi", saved.getName());
        assertEquals(7L, saved.getAirline().getId());
        verify(services).save(input);
    }

    @Test void airlineCannotEditSharedOrForeignService() {
        Service global = new Service(); global.setId(4L); global.setName("Wi-Fi");
        when(services.findById(4L)).thenReturn(Optional.of(global));
        Service changes = new Service(); changes.setName("Renamed");
        assertThrows(org.springframework.security.access.AccessDeniedException.class,
                () -> service.updateForAirline(7L, 4L, changes));
    }

    @Test void airlineCanEditOwnService() {
        Airline airline = new Airline(); airline.setId(7L);
        Service own = new Service(); own.setId(8L); own.setName("Wi-Fi"); own.setAirline(airline);
        when(services.findById(8L)).thenReturn(Optional.of(own));
        when(services.existsByAirline_IdAndNameIgnoreCase(7L, "Onboard Wi-Fi")).thenReturn(false);
        when(services.save(own)).thenReturn(own);
        Service changes = new Service(); changes.setName(" Onboard Wi-Fi "); changes.setDescription("Internet on board");
        Service saved = service.updateForAirline(7L, 8L, changes);
        assertEquals("Onboard Wi-Fi", saved.getName());
        assertEquals("Internet on board", saved.getDescription());
        assertEquals(7L, saved.getAirline().getId());
    }

    // DA-8 (audit 03, A-16): deleting an own service detaches it from all flights first.
    @Test void deletingAnOwnServiceDetachesItFromFlightsFirst() {
        Airline airline = new Airline(); airline.setId(7L);
        Service own = new Service(); own.setId(5L); own.setName("Wi-Fi"); own.setAirline(airline);
        when(services.findById(5L)).thenReturn(Optional.of(own));
        service.deleteForAirline(7L, 5L);
        var order = inOrder(associations, services);
        order.verify(associations).deleteAllForService(5L);
        order.verify(services).deleteById(5L);
    }
}
