package com.flightplatform.backend.service;

import com.flightplatform.backend.entity.Flight;
import com.flightplatform.backend.entity.FlightService;
import com.flightplatform.backend.entity.FlightServiceId;
import com.flightplatform.backend.entity.Service;
import com.flightplatform.backend.exception.DuplicateResourceException;
import com.flightplatform.backend.exception.BusinessRuleException;
import com.flightplatform.backend.exception.ResourceNotFoundException;
import com.flightplatform.backend.repository.FlightRepository;
import com.flightplatform.backend.repository.FlightServiceRepository;
import com.flightplatform.backend.repository.ServiceRepository;
import com.flightplatform.backend.repository.AddonRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.transaction.annotation.Transactional;
import java.util.List;
import java.util.LinkedHashMap;
import java.util.Set;
import java.util.stream.Collectors;

@org.springframework.stereotype.Service("flightServiceAssociationService")
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class FlightServiceAssociationService {
    private final FlightRepository flightRepository;
    private final ServiceRepository serviceRepository;
    private final AddonRepository addonRepository;
    private final FlightServiceRepository associationRepository;

    public List<Service> getServicesForFlight(Long flightId) {
        Flight flight = flightRepository.findById(flightId).orElseThrow(() -> new ResourceNotFoundException("Flight", flightId));
        Set<Long> operators = flight.getSegments().stream().map(segment -> segment.getAirline().getId()).collect(Collectors.toSet());
        Set<String> paidAddonNames = addonRepository.findAll().stream().map(addon -> addon.getName().trim().toLowerCase(java.util.Locale.ROOT))
                .collect(Collectors.toSet());
        paidAddonNames.add("seat selection");
        LinkedHashMap<Long, Service> resolved = new LinkedHashMap<>();
        serviceRepository.findByAirlineIsNullOrderByNameAsc().stream()
                .filter(service -> !paidAddonNames.contains(service.getName().trim().toLowerCase(java.util.Locale.ROOT)))
                .forEach(service -> resolved.put(service.getId(), service));
        if (!operators.isEmpty()) serviceRepository.findByAirline_IdInOrderByNameAsc(operators)
                .stream().filter(service -> !paidAddonNames.contains(service.getName().trim().toLowerCase(java.util.Locale.ROOT)))
                .forEach(service -> resolved.put(service.getId(), service));
        associationRepository.findByFlight_Id(flightId).stream().map(FlightService::getService)
                .filter(service -> !paidAddonNames.contains(service.getName().trim().toLowerCase(java.util.Locale.ROOT)))
                .filter(service -> resolved.containsKey(service.getId()))
                .forEach(service -> resolved.putIfAbsent(service.getId(), service));
        return List.copyOf(resolved.values());
    }

    @Transactional
    public void attachGlobalServicesToFlight(Long flightId) {
        Flight flight = flightRepository.findById(flightId).orElseThrow(() -> new ResourceNotFoundException("Flight", flightId));
        for (Service service : serviceRepository.findByAirlineIsNullOrderByNameAsc()) {
            if (associationRepository.existsByFlight_IdAndService_Id(flightId, service.getId())) continue;
            FlightService association = new FlightService();
            association.setId(new FlightServiceId(flightId, service.getId()));
            association.setFlight(flight);
            association.setService(service);
            associationRepository.save(association);
        }
    }

    @Transactional
    public void attachGlobalServiceToAllFlights(Long serviceId) {
        Service service = serviceRepository.findById(serviceId)
                .orElseThrow(() -> new ResourceNotFoundException("Service", serviceId));
        if (service.getAirline() != null) throw new BusinessRuleException("Only shared global services can be attached automatically");
        for (Flight flight : flightRepository.findAll()) {
            if (associationRepository.existsByFlight_IdAndService_Id(flight.getId(), serviceId)) continue;
            FlightService association = new FlightService();
            association.setId(new FlightServiceId(flight.getId(), serviceId));
            association.setFlight(flight);
            association.setService(service);
            associationRepository.save(association);
        }
    }

    @Transactional
    public FlightService associate(Long flightId, Long serviceId) {
        Flight flight = flightRepository.findById(flightId).orElseThrow(() -> new ResourceNotFoundException("Flight", flightId));
        Service service = serviceRepository.findById(serviceId).orElseThrow(() -> new ResourceNotFoundException("Service", serviceId));
        if (associationRepository.existsByFlight_IdAndService_Id(flightId, serviceId)) {
            throw new DuplicateResourceException("Service is already associated with this flight");
        }
        FlightService association = new FlightService();
        association.setId(new FlightServiceId(flightId, serviceId));
        association.setFlight(flight);
        association.setService(service);
        return associationRepository.save(association);
    }

    @Transactional
    public FlightService associateForAirline(Long flightId, Long serviceId, Long airlineId) {
        var flight = flightRepository.findById(flightId)
                .orElseThrow(() -> new ResourceNotFoundException("Flight", flightId));
        if (!airlineId.equals(flight.getAirline().getId()))
            throw new org.springframework.security.access.AccessDeniedException("You can only manage services on your airline's flights");
        var service = serviceRepository.findById(serviceId)
                .orElseThrow(() -> new ResourceNotFoundException("Service", serviceId));
        if (service.getAirline() != null && !airlineId.equals(service.getAirline().getId()))
            throw new org.springframework.security.access.AccessDeniedException("This service belongs to another airline");
        return associate(flightId, serviceId);
    }

    @Transactional
    public void remove(Long flightId, Long serviceId) {
        FlightServiceId id = new FlightServiceId(flightId, serviceId);
        FlightService association = associationRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Flight-service association not found"));
        associationRepository.delete(association);
    }
}
