package com.flightplatform.backend.service;

import com.flightplatform.backend.entity.Service;
import com.flightplatform.backend.exception.BusinessRuleException;
import com.flightplatform.backend.exception.DuplicateResourceException;
import com.flightplatform.backend.exception.ResourceNotFoundException;
import com.flightplatform.backend.repository.ServiceRepository;
import com.flightplatform.backend.repository.AirlineRepository;
import com.flightplatform.backend.repository.FlightServiceRepository;
import com.flightplatform.backend.entity.Airline;
import lombok.RequiredArgsConstructor;
import org.springframework.transaction.annotation.Transactional;
import java.util.List;

@org.springframework.stereotype.Service("catalogService")
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class ServiceService {
    private final ServiceRepository serviceRepository;
    private final FlightServiceRepository flightServiceRepository;
    private final AirlineRepository airlineRepository;
    private final FlightServiceAssociationService flightServiceAssociationService;

    public Service getById(Long id) { return serviceRepository.findById(id).orElseThrow(() -> new ResourceNotFoundException("Service", id)); }
    public List<Service> getAll() { return serviceRepository.findAll(); }
    public List<Service> getGlobalServices() { return serviceRepository.findByAirlineIsNullOrderByNameAsc(); }
    public List<Service> getAirlineServices(Long airlineId) { return serviceRepository.findByAirline_IdOrderByNameAsc(airlineId); }
    public Service getByName(String name) {
        String normalized = AirlineService.requireText(name, "Service name");
        return serviceRepository.findByAirlineIsNullAndNameIgnoreCase(normalized).orElseThrow(() -> new ResourceNotFoundException("Global service not found: " + normalized));
    }

    @Transactional
    public Service create(Service service) {
        validate(service);
        service.setId(null);
        service.setName(service.getName().trim());
        if (serviceRepository.existsByAirlineIsNullAndNameIgnoreCase(service.getName())) throw new DuplicateResourceException("A global service with this name already exists");
        Service saved = serviceRepository.save(service);
        flightServiceAssociationService.attachGlobalServiceToAllFlights(saved.getId());
        return saved;
    }

    @Transactional
    public Service update(Long id, Service changes) {
        validate(changes);
        Service existing = getById(id);
        String name = changes.getName().trim();
        ensureNameAvailable(existing, name, id);
        existing.setName(name);
        existing.setDescription(AirlineService.trimToNull(changes.getDescription()));
        return serviceRepository.save(existing);
    }

    @Transactional
    public void delete(Long id) {
        getById(id);
        // DD-1 = A: services are descriptive and bookings do not snapshot them, so detach from every flight, then delete.
        flightServiceRepository.deleteAllForService(id);
        serviceRepository.deleteById(id);
    }

    @Transactional
    public Service createForAirline(Long airlineId, Service input) {
        validate(input);
        String name = input.getName().trim();
        if (serviceRepository.existsByAirline_IdAndNameIgnoreCase(airlineId, name))
            throw new DuplicateResourceException("A service with this name already exists in your airline catalog");
        Airline airline = airlineRepository.findById(airlineId)
                .orElseThrow(() -> new ResourceNotFoundException("Airline", airlineId));
        input.setId(null);
        input.setName(name);
        input.setDescription(AirlineService.trimToNull(input.getDescription()));
        input.setAirline(airline);
        return serviceRepository.save(input);
    }

    @Transactional
    public Service updateForAirline(Long airlineId, Long id, Service changes) {
        validate(changes);
        Service existing = getById(id);
        requireOwner(existing, airlineId);
        String name = changes.getName().trim();
        if (serviceRepository.existsByAirline_IdAndNameIgnoreCase(airlineId, name)
                && !existing.getName().equalsIgnoreCase(name))
            throw new DuplicateResourceException("A service with this name already exists in your airline catalog");
        existing.setName(name);
        existing.setDescription(AirlineService.trimToNull(changes.getDescription()));
        return serviceRepository.save(existing);
    }

    @Transactional
    public void deleteForAirline(Long airlineId, Long id) {
        Service existing = getById(id);
        requireOwner(existing, airlineId);
        // DA-8 (A-16): an own service is detached from every flight (one bulk statement) and then deleted.
        flightServiceRepository.deleteAllForService(id);
        serviceRepository.deleteById(id);
    }

    private static void requireOwner(Service service, Long airlineId) {
        if (service.getAirline() == null || !airlineId.equals(service.getAirline().getId()))
            throw new org.springframework.security.access.AccessDeniedException("You can only manage services owned by your airline");
    }

    private void ensureNameAvailable(Service existing, String name, Long id) {
        boolean duplicate = existing.getAirline() == null
                ? serviceRepository.existsByAirlineIsNullAndNameIgnoreCase(name)
                : serviceRepository.existsByAirline_IdAndNameIgnoreCase(existing.getAirline().getId(), name);
        if (duplicate && !existing.getName().equalsIgnoreCase(name))
            throw new DuplicateResourceException("Service name already exists in this catalog");
    }

    private static void validate(Service service) {
        if (service == null) throw new BusinessRuleException("Service is required");
        AirlineService.requireText(service.getName(), "Service name");
    }
}
