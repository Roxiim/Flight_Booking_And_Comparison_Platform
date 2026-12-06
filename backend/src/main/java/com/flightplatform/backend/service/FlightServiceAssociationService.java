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

    /**
     * Public list of a flight's descriptive services, as the customer sees them in the search: only the services
     * attached to the flight, without those named like a paid add-on ({@link CustomerServiceRules}).
     * The airline admin screens use {@link #attachedServices(Long)}, which keeps every attached service.
     */
    public List<Service> getServicesForFlight(Long flightId) {
        if (!flightRepository.existsById(flightId)) throw new ResourceNotFoundException("Flight", flightId);
        java.util.Set<String> paid = CustomerServiceRules.paidProductNames(addonRepository.findAll());
        return attachedServices(flightId).stream().filter(service -> CustomerServiceRules.visibleToCustomers(service, paid)).toList();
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
        // P-03: one query for the future, bookable flights without this service, then batched inserts by reference.
        List<Long> flightIds = entityManager.createQuery(
                        "select f.id from Flight f where f.departureTime > :now and f.status in :bookable "
                                + "and not exists (select a.id from FlightService a where a.flight = f and a.service.id = :serviceId)", Long.class)
                .setParameter("now", java.time.LocalDateTime.now())
                .setParameter("bookable", List.of(com.flightplatform.backend.entity.FlightStatus.SCHEDULED, com.flightplatform.backend.entity.FlightStatus.DELAYED))
                .setParameter("serviceId", serviceId)
                .getResultList();
        int pending = 0;
        for (Long flightId : flightIds) {
            FlightService association = new FlightService();
            association.setId(new FlightServiceId(flightId, serviceId));
            association.setFlight(entityManager.getReference(Flight.class, flightId));
            association.setService(entityManager.getReference(Service.class, serviceId));
            entityManager.persist(association);
            if (++pending % FlightAddonPricingService.PROVISIONING_BATCH == 0) { entityManager.flush(); entityManager.clear(); }
        }
        entityManager.flush();
        entityManager.clear();
    }

    /** M-2: attaches an airline's own service to all its upcoming scheduled or delayed flights that lack it (batched). */
    @Transactional
    public long attachOwnServiceToUpcomingFlights(Long serviceId, Long airlineId) {
        Service service = requireOwnService(serviceId, airlineId);
        List<Long> flightIds = entityManager.createQuery(
                        "select f.id from Flight f where f.airline.id = :airlineId and f.departureTime > :now and f.status in :bookable "
                                + "and not exists (select a.id from FlightService a where a.flight = f and a.service.id = :serviceId)", Long.class)
                .setParameter("airlineId", airlineId)
                .setParameter("now", java.time.LocalDateTime.now())
                .setParameter("bookable", List.of(com.flightplatform.backend.entity.FlightStatus.SCHEDULED, com.flightplatform.backend.entity.FlightStatus.DELAYED))
                .setParameter("serviceId", service.getId())
                .getResultList();
        int pending = 0;
        for (Long flightId : flightIds) {
            FlightService association = new FlightService();
            association.setId(new FlightServiceId(flightId, serviceId));
            association.setFlight(entityManager.getReference(Flight.class, flightId));
            association.setService(entityManager.getReference(Service.class, serviceId));
            entityManager.persist(association);
            if (++pending % FlightAddonPricingService.PROVISIONING_BATCH == 0) { entityManager.flush(); entityManager.clear(); }
        }
        entityManager.flush();
        entityManager.clear();
        return flightIds.size();
    }

    /** M-2: removes an airline's own service from every flight in one statement. */
    @Transactional
    public long detachOwnServiceFromAllFlights(Long serviceId, Long airlineId) {
        requireOwnService(serviceId, airlineId);
        return associationRepository.deleteAllForService(serviceId);
    }

    /** M-2: services actually attached to a flight (what the customer sees on the flight details). */
    public List<Service> attachedServices(Long flightId) {
        return associationRepository.findByFlight_Id(flightId).stream().map(FlightService::getService)
                .sorted(java.util.Comparator.comparing(Service::getName, String.CASE_INSENSITIVE_ORDER)).toList();
    }

    private Service requireOwnService(Long serviceId, Long airlineId) {
        Service service = serviceRepository.findById(serviceId)
                .orElseThrow(() -> new ResourceNotFoundException("Service", serviceId));
        if (service.getAirline() == null || !airlineId.equals(service.getAirline().getId()))
            throw new org.springframework.security.access.AccessDeniedException("You can only manage services owned by your airline");
        return service;
    }

    @jakarta.persistence.PersistenceContext
    private jakarta.persistence.EntityManager entityManager;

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
