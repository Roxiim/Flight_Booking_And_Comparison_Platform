package com.flightplatform.backend.service;

import com.flightplatform.backend.entity.Flight;
import com.flightplatform.backend.entity.Airline;
import com.flightplatform.backend.entity.Service;
import com.flightplatform.backend.exception.DuplicateResourceException;
import com.flightplatform.backend.repository.FlightServiceRepository;
import com.flightplatform.backend.repository.FlightRepository;
import com.flightplatform.backend.repository.ServiceRepository;
import com.flightplatform.backend.repository.AddonRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import java.util.Optional;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class FlightServiceAssociationServiceTest {
    @Mock ServiceRepository services;
    @Mock FlightRepository flights;
    @Mock FlightServiceRepository associations;
    @Mock AddonRepository addons;
    @InjectMocks FlightServiceAssociationService service;

    @Test void rejectsDuplicateFlightServiceAssociation() {
        when(flights.findById(1L)).thenReturn(Optional.of(new Flight()));
        when(services.findById(2L)).thenReturn(Optional.of(new Service()));
        when(associations.existsByFlight_IdAndService_Id(1L, 2L)).thenReturn(true);
        assertThrows(DuplicateResourceException.class, () -> service.associate(1L, 2L));
        verify(associations, never()).save(any());
    }

    @Test void airlineCannotAssociateAnotherAirlinesPrivateService() {
        Airline airlineA = new Airline(); airlineA.setId(1L);
        Airline airlineB = new Airline(); airlineB.setId(2L);
        Flight flight = new Flight(); flight.setAirline(airlineA);
        Service privateService = new Service(); privateService.setAirline(airlineB);
        when(flights.findById(10L)).thenReturn(Optional.of(flight));
        when(services.findById(20L)).thenReturn(Optional.of(privateService));
        assertThrows(org.springframework.security.access.AccessDeniedException.class,
                () -> service.associateForAirline(10L, 20L, 1L));
        verify(associations, never()).save(any());
    }

    @Test void airlineCanAssociateGlobalAndItsOwnServices() {
        Airline airline = new Airline(); airline.setId(1L);
        Flight flight = new Flight(); flight.setAirline(airline);
        Service global = new Service(); global.setId(11L); global.setName("Shared service");
        Service own = new Service(); own.setId(12L); own.setName("Private service"); own.setAirline(airline);
        when(flights.findById(5L)).thenReturn(Optional.of(flight));
        when(services.findById(11L)).thenReturn(Optional.of(global));
        when(services.findById(12L)).thenReturn(Optional.of(own));
        when(associations.save(any())).thenAnswer(invocation -> invocation.getArgument(0));
        assertEquals(global, service.associateForAirline(5L, 11L, 1L).getService());
        assertEquals(own, service.associateForAirline(5L, 12L, 1L).getService());
        verify(associations).save(argThat(item -> item.getService().equals(global)));
        verify(associations).save(argThat(item -> item.getService().equals(own)));
    }
}
