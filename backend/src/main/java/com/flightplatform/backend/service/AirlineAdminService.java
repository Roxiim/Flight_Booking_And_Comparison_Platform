package com.flightplatform.backend.service;

import com.flightplatform.backend.dto.AirlineAdminDtos;
import com.flightplatform.backend.dto.AirlineBookingDtos;
import com.flightplatform.backend.dto.DtoMapper;
import com.flightplatform.backend.dto.EntityMapper;
import com.flightplatform.backend.dto.FlightDtos;
import com.flightplatform.backend.dto.FlightAddonPriceDtos;
import com.flightplatform.backend.dto.AirlinePricingDtos;
import com.flightplatform.backend.entity.Addon;
import com.flightplatform.backend.entity.FlightAddonPrice;
import com.flightplatform.backend.entity.Airline;
import com.flightplatform.backend.entity.Aircraft;
import com.flightplatform.backend.entity.AircraftSeat;
import com.flightplatform.backend.entity.BoardingPass;
import com.flightplatform.backend.entity.Booking;
import com.flightplatform.backend.entity.BookingFlight;
import com.flightplatform.backend.entity.BookingSeat;
import com.flightplatform.backend.entity.BookingSeatStatus;
import com.flightplatform.backend.entity.BookingStatus;
import com.flightplatform.backend.entity.BookingAddon;
import com.flightplatform.backend.entity.Payment;
import com.flightplatform.backend.entity.PaymentStatus;
import com.flightplatform.backend.entity.FlightSegment;
import com.flightplatform.backend.entity.Passenger;
import com.flightplatform.backend.entity.Flight;
import com.flightplatform.backend.entity.FlightFare;
import com.flightplatform.backend.entity.FlightStatus;
import com.flightplatform.backend.exception.BusinessRuleException;
import com.flightplatform.backend.exception.ResourceNotFoundException;
import com.flightplatform.backend.repository.AirlineRepository;
import com.flightplatform.backend.repository.AircraftRepository;
import com.flightplatform.backend.repository.AircraftSeatRepository;
import com.flightplatform.backend.repository.AddonRepository;
import com.flightplatform.backend.repository.FlightAddonPriceRepository;
import com.flightplatform.backend.repository.BookingFlightRepository;
import com.flightplatform.backend.repository.BookingRepository;
import com.flightplatform.backend.repository.BookingSeatRepository;
import com.flightplatform.backend.repository.BookingAddonRepository;
import com.flightplatform.backend.repository.PaymentRepository;
import com.flightplatform.backend.repository.FlightRepository;
import com.flightplatform.backend.repository.FlightSegmentRepository;
import com.flightplatform.backend.repository.PassengerRepository;
import com.flightplatform.backend.security.AuthorizationService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.LinkedHashMap;
import java.util.Set;
import java.util.HashSet;
import java.util.Comparator;
import java.util.ArrayList;
import java.math.BigDecimal;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class AirlineAdminService {
    private static final List<FlightStatus> BOOKABLE = List.of(FlightStatus.SCHEDULED, FlightStatus.DELAYED);
    private final AuthorizationService authorization;
    private final AirlineRepository airlineRepository;
    private final FlightRepository flightRepository;
    private final FlightSegmentRepository flightSegmentRepository;
    private final BookingFlightRepository bookingFlightRepository;
    private final BookingRepository bookingRepository;
    private final BookingSeatRepository bookingSeatRepository;
    private final BookingAddonRepository bookingAddonRepository;
    private final PaymentRepository paymentRepository;
    private final PassengerRepository passengerRepository;
    private final AircraftRepository aircraftRepository;
    private final AircraftSeatRepository aircraftSeatRepository;
    private final AddonRepository addonRepository;
    private final FlightAddonPriceRepository flightAddonPriceRepository;
    private final FlightService flightService;
    private final FlightFareService fareService;
    private final AircraftService aircraftService;
    private final AircraftSeatService aircraftSeatService;
    private final FlightServiceAssociationService flightServiceAssociationService;
    private final com.flightplatform.backend.repository.FlightFareRepository fareRepository;

    public AirlineAdminDtos.Dashboard dashboard() {
        Long airlineId = authorization.currentAirlineId();
        Airline airline = airlineRepository.findById(airlineId)
                .orElseThrow(() -> new ResourceNotFoundException("Airline", airlineId));
        LocalDateTime now = LocalDateTime.now();
        long active = flightRepository.countByAirline_IdAndStatusIn(airlineId, BOOKABLE);
        long upcomingCount = flightRepository.countByAirline_IdAndDepartureTimeAfterAndStatusIn(airlineId, now, BOOKABLE);
        List<FlightDtos.SummaryResponse> upcoming = flightRepository
                .findTop8ByAirline_IdAndDepartureTimeAfterAndStatusInOrderByDepartureTimeAsc(airlineId, now, BOOKABLE)
                .stream().map(flight -> DtoMapper.flightSummary(flightService.getById(flight.getId()))).toList();
        return new AirlineAdminDtos.Dashboard(DtoMapper.airline(airline),
                new AirlineAdminDtos.Statistics(
                        flightRepository.countByAirline_Id(airlineId), upcomingCount, active,
                        flightRepository.countByAirline_IdAndStatus(airlineId, FlightStatus.CANCELLED),
                        bookingFlightRepository.countDistinctBookingsForAirline(airlineId),
                        passengerRepository.countDistinctForAirline(airlineId)), upcoming);
    }

    private static final List<String> FLIGHT_SORTS = List.of("departureTime", "flightNumber");

    /**
     * A-08: one page of the airline's own flights, filtered in the database. {@code departure} = UPCOMING (default),
     * PAST or ALL. Invalid paging, sorting or filter values are rejected instead of being silently replaced.
     */
    public AirlineAdminDtos.FlightList flights(String search, String origin, String destination, LocalDate date,
            FlightStatus status, String departure, int page, int size, String sortBy, String direction) {
        Long airlineId = authorization.currentAirlineId();
        String when = departure == null || departure.isBlank() ? "UPCOMING" : departure.trim().toUpperCase(Locale.ROOT);
        if (!List.of("UPCOMING", "PAST", "ALL").contains(when)) throw new BusinessRuleException("departure must be UPCOMING, PAST or ALL");
        if (page < 0 || size < 1 || size > 100) throw new BusinessRuleException("Page must be non-negative and size must be between 1 and 100");
        if (!FLIGHT_SORTS.contains(sortBy)) throw new BusinessRuleException("sortBy must be departureTime or flightNumber");
        Sort.Direction order = direction == null || direction.isBlank() ? ("PAST".equals(when) ? Sort.Direction.DESC : Sort.Direction.ASC)
                : switch (direction.trim().toLowerCase(Locale.ROOT)) {
                    case "asc" -> Sort.Direction.ASC;
                    case "desc" -> Sort.Direction.DESC;
                    default -> throw new BusinessRuleException("direction must be asc or desc");
                };
        String term = normalizedSearch(search);
        String from = normalizedCode(origin), to = normalizedCode(destination);
        LocalDateTime now = LocalDateTime.now();
        org.springframework.data.jpa.domain.Specification<Flight> spec = (root, query, cb) -> {
            List<jakarta.persistence.criteria.Predicate> where = new ArrayList<>();
            where.add(cb.equal(root.get("airline").get("id"), airlineId));
            if ("UPCOMING".equals(when)) where.add(cb.greaterThan(root.get("departureTime"), now));
            if ("PAST".equals(when)) where.add(cb.lessThanOrEqualTo(root.get("departureTime"), now));
            if (status != null) where.add(cb.equal(root.get("status"), status));
            if (from != null) where.add(cb.equal(cb.upper(root.get("originAirport").get("iataCode")), from));
            if (to != null) where.add(cb.equal(cb.upper(root.get("destinationAirport").get("iataCode")), to));
            if (date != null) {
                where.add(cb.greaterThanOrEqualTo(root.get("departureTime"), date.atStartOfDay()));
                where.add(cb.lessThan(root.get("departureTime"), date.plusDays(1).atStartOfDay()));
            }
            if (term != null) {
                String like = "%" + term + "%";
                var legs = query.subquery(Long.class);
                var leg = legs.from(FlightSegment.class);
                legs.select(leg.get("id")).where(cb.equal(leg.get("flight"), root), cb.like(cb.lower(leg.get("flightNumber")), like));
                where.add(cb.or(cb.like(cb.lower(root.get("flightNumber")), like),
                        cb.like(cb.lower(root.get("originAirport").get("iataCode")), like),
                        cb.like(cb.lower(root.get("destinationAirport").get("iataCode")), like),
                        cb.exists(legs)));
            }
            return cb.and(where.toArray(jakarta.persistence.criteria.Predicate[]::new));
        };
        Page<Flight> result = flightRepository.findAll(spec, PageRequest.of(page, size, Sort.by(order, sortBy).and(Sort.by("id"))));
        List<Long> ids = result.getContent().stream().map(Flight::getId).toList();
        List<Long> booked = ids.isEmpty() ? List.of() : bookingFlightRepository.findBookedFlightIds(ids);
        return new AirlineAdminDtos.FlightList(com.flightplatform.backend.dto.PageResponse.from(result,
                flight -> DtoMapper.flightDetails(flightService.getById(flight.getId()))), booked);
    }

    /**
     * A-08: lightweight picker for the seat map and the manifest: the airline's own flights and the itineraries in
     * which it operates a segment (DA-6), without fares, services or add-ons.
     */
    public List<AirlineAdminDtos.FlightOption> flightOptions(String search, String departure, Long aircraftId, int limit) {
        Long airlineId = authorization.currentAirlineId();
        String when = departure == null || departure.isBlank() ? "UPCOMING" : departure.trim().toUpperCase(Locale.ROOT);
        if (!List.of("UPCOMING", "PAST", "ALL").contains(when)) throw new BusinessRuleException("departure must be UPCOMING, PAST or ALL");
        if (limit < 1 || limit > 100) throw new BusinessRuleException("limit must be between 1 and 100");
        if (aircraftId != null) authorization.requireAircraftAccess(aircraftId);
        String term = normalizedSearch(search);
        LocalDateTime now = LocalDateTime.now();
        org.springframework.data.jpa.domain.Specification<Flight> spec = (root, query, cb) -> {
            var operated = query.subquery(Long.class);
            var leg = operated.from(FlightSegment.class);
            operated.select(leg.get("id")).where(cb.equal(leg.get("flight"), root), cb.equal(leg.get("airline").get("id"), airlineId));
            List<jakarta.persistence.criteria.Predicate> where = new ArrayList<>();
            where.add(cb.or(cb.equal(root.get("airline").get("id"), airlineId), cb.exists(operated)));
            if ("UPCOMING".equals(when)) where.add(cb.greaterThan(root.get("departureTime"), now));
            if ("PAST".equals(when)) where.add(cb.lessThanOrEqualTo(root.get("departureTime"), now));
            if (aircraftId != null) {
                var flown = query.subquery(Long.class);
                var flownLeg = flown.from(FlightSegment.class);
                flown.select(flownLeg.get("id")).where(cb.equal(flownLeg.get("flight"), root), cb.equal(flownLeg.get("aircraft").get("id"), aircraftId));
                where.add(cb.exists(flown));
            }
            if (term != null) {
                String like = "%" + term + "%";
                var numbers = query.subquery(Long.class);
                var numbered = numbers.from(FlightSegment.class);
                numbers.select(numbered.get("id")).where(cb.equal(numbered.get("flight"), root), cb.like(cb.lower(numbered.get("flightNumber")), like));
                where.add(cb.or(cb.like(cb.lower(root.get("flightNumber")), like),
                        cb.like(cb.lower(root.get("originAirport").get("iataCode")), like),
                        cb.like(cb.lower(root.get("destinationAirport").get("iataCode")), like),
                        cb.exists(numbers)));
            }
            return cb.and(where.toArray(jakarta.persistence.criteria.Predicate[]::new));
        };
        Sort.Direction order = "PAST".equals(when) ? Sort.Direction.DESC : Sort.Direction.ASC;
        return flightRepository.findAll(spec, PageRequest.of(0, limit, Sort.by(order, "departureTime").and(Sort.by("id"))))
                .getContent().stream().map(flight -> new AirlineAdminDtos.FlightOption(flight.getId(), flight.getFlightNumber(),
                        flight.getOriginAirport().getIataCode(), flight.getDestinationAirport().getIataCode(),
                        flight.getDepartureTime(), flight.getStatus(), flight.getAirline().getId().equals(airlineId),
                        flight.getSegments().stream().sorted(Comparator.comparing(FlightSegment::getSequenceNumber))
                                .map(segment -> new AirlineAdminDtos.SegmentOption(segment.getId(), segment.getSequenceNumber(),
                                        segment.getFlightNumber(), segment.getOriginAirport().getIataCode(),
                                        segment.getDestinationAirport().getIataCode(), segment.getDepartureTime(),
                                        segment.getAirline().getId().equals(airlineId),
                                        segment.getAirline().getId().equals(airlineId) ? segment.getGate() : null)).toList()))
                .toList();
    }

    /** M-2: the services actually attached to one flight (what the customer sees). */
    public List<com.flightplatform.backend.dto.ServiceDtos.Response> flightServices(Long flightId) {
        authorization.requireFlightReadAccess(flightId);
        return flightServiceAssociationService.attachedServices(flightId).stream().map(DtoMapper::service).toList();
    }

    public FlightDtos.DetailsResponse flight(Long id) {
        authorization.requireFlightReadAccess(id); // DA-6: segment operators may read the itinerary.
        return DtoMapper.flightDetails(flightService.getById(id));
    }

    @Transactional
    public FlightDtos.DetailsResponse create(AirlineAdminDtos.FlightRequest request) {
        Long airlineId = authorization.currentAirlineId();
        FlightDtos.Request flightRequest = toFlightRequest(airlineId, request, null);
        validateAircraftOwnership(flightRequest.segments().stream().map(FlightDtos.SegmentRequest::aircraftId).toList());
        Flight saved = flightService.create(EntityMapper.flight(flightRequest));
        fareService.create(saved.getId(), baseFare(request));
        return DtoMapper.flightDetails(flightService.getById(saved.getId()));
    }

    @Transactional
    public FlightDtos.DetailsResponse update(Long id, AirlineAdminDtos.FlightRequest request) {
        authorization.requireFlightAccess(id);
        Long airlineId = authorization.currentAirlineId();
        Flight existing = flightService.getById(id);
        FlightDtos.Request flightRequest = keepForeignSegments(existing, toFlightRequest(airlineId, request, existing.getStatus()), airlineId);
        validateAircraftOwnership(flightRequest.segments().stream().filter(segment -> airlineId.equals(segment.airlineId()))
                .map(FlightDtos.SegmentRequest::aircraftId).toList());
        flightService.update(id, EntityMapper.flight(flightRequest));

        FlightFare fare = fareService.getByFlight(id).stream().filter(FlightFare::isBaseTicket).findFirst().orElse(null);
        var incoming = baseFare(request);
        if (fare == null) fareService.create(id, incoming);
        else if (fare.getPrice().compareTo(incoming.getPrice()) != 0
                || !fare.getCurrency().equalsIgnoreCase(incoming.getCurrency())) {
            // A-01 (DA-1): the flight editor changes only the price; the fare conditions are edited in Pricing.
            incoming.setChangesAllowed(fare.getChangesAllowed());
            incoming.setRefundAllowed(fare.getRefundAllowed());
            incoming.setId(fare.getId());
            fareService.update(fare.getId(), incoming);
        }
        return DtoMapper.flightDetails(flightService.getById(id));
    }

    @Transactional
    public FlightDtos.DetailsResponse changeStatus(Long id, FlightStatus status) {
        authorization.requireFlightAccess(id);
        flightService.changeStatus(id, status);
        return DtoMapper.flightDetails(flightService.getById(id));
    }

    /** DA-7 + DA-1: the base fare editor of the Pricing screen; the currency is always EUR (DA-2). */
    @Transactional
    public com.flightplatform.backend.dto.FlightFareDtos.Response saveBaseFare(Long flightId, AirlinePricingDtos.FareRequest request) {
        authorization.requireFlightAccess(flightId);
        FlightFare existing = fareService.getByFlight(flightId).stream().filter(FlightFare::isBaseTicket).findFirst().orElse(null);
        FlightFare changes = new FlightFare();
        changes.setFareName("Base ticket");
        changes.setPrice(request.price());
        changes.setCurrency("EUR");
        changes.setPersonalItemIncluded(true);
        changes.setCabinBagIncluded(false);
        changes.setCheckedBagsIncluded(0);
        changes.setChangesAllowed(request.changesAllowed() != null ? request.changesAllowed() : existing != null && Boolean.TRUE.equals(existing.getChangesAllowed()));
        changes.setRefundAllowed(request.refundAllowed() != null ? request.refundAllowed() : existing != null && Boolean.TRUE.equals(existing.getRefundAllowed()));
        FlightFare saved = existing == null ? fareService.create(flightId, changes) : fareService.update(existing.getId(), changes);
        return DtoMapper.fare(saved);
    }

    @Transactional
    public com.flightplatform.backend.dto.ServiceDtos.Response attachService(Long flightId, Long serviceId) {
        authorization.requireFlightAccess(flightId);
        return DtoMapper.service(flightServiceAssociationService
                .associateForAirline(flightId, serviceId, authorization.currentAirlineId()).getService());
    }

    @Transactional
    public void detachService(Long flightId, Long serviceId) {
        authorization.requireFlightAccess(flightId);
        flightServiceAssociationService.remove(flightId, serviceId);
    }

    @Transactional
    public void deleteAircraft(Long id) {
        authorization.requireAircraftAccess(id);
        aircraftService.delete(id);
    }

    @Transactional
    public FlightDtos.DetailsResponse cancel(Long id) {
        authorization.requireFlightAccess(id);
        return DtoMapper.flightDetails(flightService.cancel(id));
    }

    @Transactional
    public void delete(Long id) {
        authorization.requireFlightAccess(id);
        flightService.delete(id);
    }

    public AirlineAdminDtos.AircraftList aircraft(String search, String model) {
        Long airlineId = authorization.currentAirlineId();
        String term = search == null ? "" : search.trim().toLowerCase(Locale.ROOT);
        String modelFilter = model == null ? "" : model.trim().toLowerCase(Locale.ROOT);
        // A-08: seat and flight counts come from grouped queries instead of loading every flight.
        Map<Long, Long> flightCounts = new java.util.HashMap<>();
        flightSegmentRepository.countFlightsPerAircraft(airlineId).forEach(row -> flightCounts.put((Long) row[0], (Long) row[1]));
        List<AirlineAdminDtos.AircraftSummary> rows = aircraftService.getByAirline(airlineId).stream()
                .filter(item -> modelFilter.isEmpty() || item.getModel().toLowerCase(Locale.ROOT).contains(modelFilter))
                .filter(item -> term.isEmpty() || item.getModel().toLowerCase(Locale.ROOT).contains(term)
                        || item.getRegistrationNumber().toLowerCase(Locale.ROOT).contains(term))
                .map(item -> new AirlineAdminDtos.AircraftSummary(DtoMapper.aircraft(item),
                        aircraftSeatRepository.countByAircraft_Id(item.getId()),
                        flightCounts.getOrDefault(item.getId(), 0L)))
                .toList();
        return new AirlineAdminDtos.AircraftList(rows);
    }

    public AirlineAdminDtos.AircraftDetails aircraftDetails(Long id) {
        authorization.requireAircraftAccess(id);
        Aircraft aircraft = aircraftService.getById(id);
        List<AircraftSeat> seats = aircraftSeatService.getByAircraft(id);
        var seatDtos = seats.stream().map(DtoMapper::aircraftSeat).toList();
        var counts = seats.stream().collect(java.util.stream.Collectors.groupingBy(
                seat -> seat.getSeatCategory().name(), java.util.stream.Collectors.counting()));
        return new AirlineAdminDtos.AircraftDetails(DtoMapper.aircraft(aircraft), seatDtos,
                flightSegmentRepository.countFlightsForAircraft(id), counts);
    }

    @Transactional
    public AirlineAdminDtos.AircraftDetails createAircraft(AirlineAdminDtos.AircraftRequest request) {
        Long airlineId = authorization.currentAirlineId();
        Aircraft created = aircraftService.create(EntityMapper.aircraft(new com.flightplatform.backend.dto.AircraftDtos.Request(
                airlineId, request.model(), request.registrationNumber(), request.totalSeats(), request.aisleAfterColumns(),
                request.standardSeatPrice())));
        return aircraftDetails(created.getId());
    }

    @Transactional
    public AirlineAdminDtos.AircraftDetails updateAircraft(Long id, AirlineAdminDtos.AircraftRequest request) {
        authorization.requireAircraftAccess(id);
        Long airlineId = authorization.currentAirlineId();
        Aircraft updated = aircraftService.update(id, EntityMapper.aircraft(new com.flightplatform.backend.dto.AircraftDtos.Request(
                airlineId, request.model(), request.registrationNumber(), request.totalSeats(), request.aisleAfterColumns(),
                request.standardSeatPrice())));
        return aircraftDetails(updated.getId());
    }

    @Transactional
    public AircraftSeat addAircraftSeat(Long aircraftId, AirlineAdminDtos.SeatRequest request) {
        authorization.requireAircraftAccess(aircraftId);
        var seatRequest = new com.flightplatform.backend.dto.AircraftSeatDtos.Request(request.seatNumber(), request.cabinClass(),
                request.seatType(), request.category(), request.additionalPrice(), request.rowNumber(), request.seatColumn());
        return aircraftSeatService.addSeat(aircraftId, EntityMapper.aircraftSeat(seatRequest));
    }

    @Transactional
    public AircraftSeat updateAircraftSeat(Long aircraftId, Long seatId, AirlineAdminDtos.SeatRequest request) {
        authorization.requireAircraftAccess(aircraftId);
        authorization.requireSeatAccess(seatId);
        AircraftSeat existing = aircraftSeatRepository.findById(seatId)
                .orElseThrow(() -> new ResourceNotFoundException("Aircraft seat", seatId));
        if (!existing.getAircraft().getId().equals(aircraftId)) {
            throw new ResourceNotFoundException("Aircraft seat", seatId);
        }
        var seatRequest = new com.flightplatform.backend.dto.AircraftSeatDtos.Request(request.seatNumber(), request.cabinClass(),
                request.seatType(), request.category(), request.additionalPrice(), request.rowNumber(), request.seatColumn());
        return aircraftSeatService.updateSeat(seatId, EntityMapper.aircraftSeat(seatRequest));
    }

    @Transactional
    public void removeAircraftSeat(Long aircraftId, Long seatId) {
        authorization.requireAircraftAccess(aircraftId);
        authorization.requireSeatAccess(seatId);
        AircraftSeat seat = aircraftSeatRepository.findById(seatId)
                .orElseThrow(() -> new ResourceNotFoundException("Aircraft seat", seatId));
        if (!seat.getAircraft().getId().equals(aircraftId)) throw new ResourceNotFoundException("Aircraft seat", seatId);
        aircraftSeatService.removeSeat(seatId);
    }

    public AirlineAdminDtos.FlightSeatConfiguration flightSeatConfiguration(Long flightId, Long segmentId) {
        authorization.requireFlightReadAccess(flightId);
        Flight flight = flightService.getById(flightId);
        var segment = flight.getSegments().stream().filter(item -> item.getId().equals(segmentId)).findFirst()
                .orElseThrow(() -> new ResourceNotFoundException("Flight segment", segmentId));
        // DA-6: the owner sees every leg; a segment operator only the legs it operates.
        if (!authorization.ownsFlight(flightId)) authorization.requireFlightSegmentAccess(segmentId);
        List<AircraftSeat> allSeats = aircraftSeatService.getByAircraft(segment.getAircraft().getId());
        var availableIds = aircraftSeatService.getAvailableForSegment(segmentId).stream()
                .map(AircraftSeat::getId).collect(java.util.stream.Collectors.toSet());
        List<AirlineAdminDtos.AdminSeatStatus> seatStatuses = allSeats.stream()
                .map(seat -> new AirlineAdminDtos.AdminSeatStatus(DtoMapper.aircraftSeat(seat), availableIds.contains(seat.getId())))
                .toList();
        return new AirlineAdminDtos.FlightSeatConfiguration(flightId, segmentId, segment.getAircraft().getId(),
                segment.getAircraft().getModel(), segment.getAircraft().getAisleAfterColumns(),
                List.of(DtoMapper.airportSummary(segment.getOriginAirport()), DtoMapper.airportSummary(segment.getDestinationAirport())),
                seatStatuses);
    }

    @Transactional
    public FlightAddonPriceDtos.Response createAddonPrice(Long flightId, AirlinePricingDtos.AddonPriceRequest request) {
        authorization.requireFlightAccess(flightId);
        requireOpenUpcomingFlight(flightId);
        validateAddonPriceRequest(request);
        Flight flight = flightRepository.findById(flightId)
                .orElseThrow(() -> new ResourceNotFoundException("Flight", flightId));
        Addon addon = addonRepository.findById(request.addonId())
                .orElseThrow(() -> new ResourceNotFoundException("Add-on", request.addonId()));
        if (flightAddonPriceRepository.existsByFlight_IdAndAddon_Id(flightId, addon.getId())) {
            throw new com.flightplatform.backend.exception.DuplicateResourceException("This add-on already has a price for the flight");
        }
        FlightAddonPrice offer = new FlightAddonPrice();
        offer.setFlight(flight);
        offer.setAddon(addon);
        offer.setPrice(request.price());
        offer.setCurrency(pricingCurrency(request.currency(), flightId));
        return addonPriceResponse(flightAddonPriceRepository.save(offer));
    }

    /** A-08: add-on offers of one flight (instead of every offer of the airline at once). */
    public List<AirlinePricingDtos.AddonPrice> addonPrices(Long flightId) {
        authorization.requireFlightAccess(flightId);
        return flightAddonPriceRepository.findByFlight_Id(flightId).stream().map(offer -> {
            Addon addon = offer.getAddon();
            return new AirlinePricingDtos.AddonPrice(flightId, addon.getId(), addon.getName(),
                    addon.getDescription(), addon.getAddonType(), addon.getBaggageWeightKg(), offer.getPrice(), offer.getCurrency());
        }).sorted(Comparator.comparing(AirlinePricingDtos.AddonPrice::name, String.CASE_INSENSITIVE_ORDER)).toList();
    }

    /** A-08: pricing statistics with count queries. */
    public AirlinePricingDtos.Summary pricingSummary() {
        Long airlineId = authorization.currentAirlineId();
        return new AirlinePricingDtos.Summary(flightRepository.countByAirline_Id(airlineId),
                fareRepository.countFlightsWithBaseFareForAirline(airlineId), fareRepository.countForAirline(airlineId),
                flightAddonPriceRepository.countForAirline(airlineId), flightAddonPriceRepository.countBaggageForAirline(airlineId));
    }

    @Transactional
    public FlightAddonPriceDtos.Response updateAddonPrice(Long flightId, Long addonId,
            AirlinePricingDtos.AddonPriceRequest request) {
        authorization.requireFlightAccess(flightId);
        requireOpenUpcomingFlight(flightId);
        validateAddonPriceRequest(request);
        if (!addonId.equals(request.addonId())) throw new BusinessRuleException("Add-on identifier cannot be changed");
        FlightAddonPrice offer = flightAddonPriceRepository.findByFlight_IdAndAddon_Id(flightId, addonId)
                .orElseThrow(() -> new ResourceNotFoundException("Flight add-on price", addonId));
        offer.setPrice(request.price());
        offer.setCurrency(pricingCurrency(request.currency(), flightId));
        return addonPriceResponse(flightAddonPriceRepository.save(offer));
    }

    @Transactional
    public void removeAddonPrice(Long flightId, Long addonId) {
        authorization.requireFlightAccess(flightId);
        requireOpenUpcomingFlight(flightId);
        if (!flightAddonPriceRepository.existsByFlight_IdAndAddon_Id(flightId, addonId)) {
            throw new ResourceNotFoundException("Flight add-on price", addonId);
        }
        flightAddonPriceRepository.deleteByFlight_IdAndAddon_Id(flightId, addonId);
    }

    /** A-14: add-on offers change only on scheduled or delayed flights that have not departed. */
    private void requireOpenUpcomingFlight(Long flightId) {
        FlightService.requireOpenAndUpcoming(flightRepository.findById(flightId)
                .orElseThrow(() -> new ResourceNotFoundException("Flight", flightId)));
    }

    private String pricingCurrency(String requested, Long flightId) {
        String currency = requested == null || requested.isBlank() ? "EUR" : requested.trim().toUpperCase(Locale.ROOT);
        List<FlightFare> baseFares = fareService.getByFlight(flightId).stream().filter(FlightFare::isBaseTicket).toList();
        if (baseFares.isEmpty()) throw new BusinessRuleException("Configure a base fare before pricing flight add-ons");
        if (!currency.equalsIgnoreCase(baseFares.getFirst().getCurrency())) {
            throw new BusinessRuleException("Add-on currency must match the flight base fare currency");
        }
        return currency;
    }

    private static void validateAddonPriceRequest(AirlinePricingDtos.AddonPriceRequest request) {
        if (request == null || request.price() == null || request.price().signum() <= 0
                || request.price().scale() > 2 || request.price().precision() > 10) {
            throw new BusinessRuleException("Paid add-on price must be greater than zero with at most two decimal places");
        }
    }

    private static FlightAddonPriceDtos.Response addonPriceResponse(FlightAddonPrice offer) {
        Addon addon = offer.getAddon();
        return new FlightAddonPriceDtos.Response(addon.getId(), addon.getName(), addon.getDescription(),
                addon.getAddonType(), addon.getBaggageWeightKg(), offer.getPrice(), offer.getCurrency(), addon.getCode());
    }

    public AirlineBookingDtos.BookingsResponse bookings(String search, String flightNumber, String origin,
            String destination, LocalDate departureDate, BookingStatus bookingStatus, PaymentStatus paymentStatus,
            int page, int size, String sortBy, String direction) {
        Long airlineId = authorization.currentAirlineId();
        int safePage = Math.max(0, page);
        int safeSize = Math.min(100, Math.max(1, size));
        String sortProperty = switch (sortBy == null ? "" : sortBy.toLowerCase(Locale.ROOT)) {
            case "reference" -> "bookingReference";
            case "status" -> "status";
            default -> "createdAt";
        };
        Sort.Direction sortDirection = "asc".equalsIgnoreCase(direction) ? Sort.Direction.ASC : Sort.Direction.DESC;
        LocalDateTime from = departureDate == null ? null : departureDate.atStartOfDay();
        LocalDateTime to = departureDate == null ? null : departureDate.plusDays(1).atStartOfDay();
        Page<Booking> rows = bookingRepository.findForAirline(airlineId, normalizedSearch(search),
                normalizedSearch(flightNumber), normalizedCode(origin), normalizedCode(destination), from, to,
                bookingStatus, paymentStatus, PageRequest.of(safePage, safeSize, sortDirection, sortProperty));
        List<AirlineBookingDtos.BookingSummary> content = rows.getContent().stream()
                .map(booking -> bookingSummary(booking, airlineId)).toList();
        AirlineBookingDtos.Statistics statistics = new AirlineBookingDtos.Statistics(
                bookingRepository.countForAirline(airlineId),
                bookingRepository.countForAirlineByStatus(airlineId, BookingStatus.CONFIRMED),
                bookingRepository.countForAirlineByStatus(airlineId, BookingStatus.CANCELLED),
                bookingRepository.countForAirlineByStatus(airlineId, BookingStatus.PENDING),
                passengerRepository.countDistinctForAirline(airlineId));
        return new AirlineBookingDtos.BookingsResponse(statistics,
                new AirlineBookingDtos.PageResponse<>(content, rows.getTotalElements(), rows.getTotalPages(), safePage, safeSize));
    }

    public AirlineBookingDtos.BookingDetails bookingDetails(Long bookingId) {
        Long airlineId = authorization.currentAirlineId();
        if (!bookingRepository.existsForAirline(bookingId, airlineId)) {
            throw new ResourceNotFoundException("Booking", bookingId);
        }
        Booking booking = bookingRepository.findById(bookingId)
                .orElseThrow(() -> new ResourceNotFoundException("Booking", bookingId));
        BookingData data = bookingData(booking, airlineId);
        var customer = new AirlineBookingDtos.Customer(
                booking.getUser().getFirstName() + " " + booking.getUser().getLastName(), booking.getUser().getEmail());
        List<AirlineBookingDtos.PaymentInfo> payments = data.bookingWideAmountAllowed()
                ? paymentRepository.findByBooking_Id(bookingId).stream().map(this::paymentInfo).toList() : List.of();
        return new AirlineBookingDtos.BookingDetails(data.summary(), customer, data.passengers(), payments);
    }

    public AirlineBookingDtos.PassengerManifest passengerManifest(String search, Long flightId, Long segmentId,
            LocalDate departureDate, BookingStatus bookingStatus, Boolean checkedIn, int page, int size, String sortBy, String direction) {
        Long airlineId = authorization.currentAirlineId();
        validateManifestOwnership(flightId, segmentId);
        int safePage = Math.max(0, page);
        int safeSize = Math.min(100, Math.max(1, size));
        String sortProperty = switch (sortBy == null ? "" : sortBy.toLowerCase(Locale.ROOT)) {
            case "seat", "seatnumber" -> "seat.seatNumber";
            case "departure" -> "fs.departureTime";
            case "sequence", "boarding" -> "pass.sequenceNumber";
            default -> "p.lastName";
        };
        Sort.Direction sortDirection = "desc".equalsIgnoreCase(direction) ? Sort.Direction.DESC : Sort.Direction.ASC;
        LocalDateTime from = departureDate == null ? null : departureDate.atStartOfDay();
        LocalDateTime to = departureDate == null ? null : departureDate.plusDays(1).atStartOfDay();
        // Check-in phase 1 (d): one row per passenger and own segment, seat or not (seats are optional now).
        Sort sort = Sort.by(sortDirection, sortProperty).and(Sort.by(Sort.Direction.ASC, "p.id")).and(Sort.by(Sort.Direction.ASC, "fs.id"));
        Page<Object[]> result = passengerRepository.findManifestForAirline(airlineId, normalizedSearch(search),
                flightId, segmentId, from, to, bookingStatus, checkedIn, PageRequest.of(safePage, safeSize, sort));
        Map<Long, List<BookingAddon>> addonRows = new LinkedHashMap<>();
        List<AirlineBookingDtos.ManifestPassenger> content = result.getContent().stream().map(row -> {
            Passenger passenger = (Passenger) row[0];
            BookingFlight bookingFlight = (BookingFlight) row[1];
            FlightSegment segment = (FlightSegment) row[2];
            BookingSeat seat = (BookingSeat) row[3];
            BoardingPass pass = (BoardingPass) row[4];
            List<BookingAddon> allAddons = addonRows.computeIfAbsent(bookingFlight.getId(), bookingAddonRepository::findByBookingFlight_Id);
            List<AirlineBookingDtos.AddonSnapshot> baggage = allAddons.stream()
                    .filter(addon -> addon.getPassenger() == null || addon.getPassenger().getId().equals(passenger.getId()))
                    .map(this::addonSnapshot).toList();
            return new AirlineBookingDtos.ManifestPassenger(
                    passenger.getFirstName() + " " + passenger.getLastName(),
                    bookingFlight.getBooking().getBookingReference(), bookingFlight.getBooking().getStatus(),
                    bookingFlight.getFlight().getId(), segment.getId(), segment.getFlightNumber(),
                    segment.getOriginAirport().getIataCode(), segment.getDestinationAirport().getIataCode(),
                    segment.getDepartureTime(),
                    seat != null ? seat.getAircraftSeat().getSeatNumber() : pass != null ? pass.getSeatNumber() : null,
                    seat == null ? null : seat.getAircraftSeat().getSeatCategory(),
                    seat == null ? null : seat.getSeatPrice(), latestPaymentStatus(bookingFlight.getBooking().getId()),
                    Boolean.TRUE.equals(bookingFlight.getFare().getPersonalItemIncluded()),
                    personalItemDimensions(bookingFlight.getFare()), baggage, pass != null,
                    pass == null ? null : pass.getBoardingGroup(), pass == null ? null : pass.getSequenceNumber());
        }).toList();
        return new AirlineBookingDtos.PassengerManifest(new AirlineBookingDtos.PageResponse<>(content,
                result.getTotalElements(), result.getTotalPages(), safePage, safeSize));
    }

    public String passengerManifestCsv(String search, Long flightId, Long segmentId, LocalDate departureDate,
            BookingStatus bookingStatus, Boolean checkedIn, String sortBy, String direction) {
        AirlineBookingDtos.PassengerManifest manifest = passengerManifest(search, flightId, segmentId,
                departureDate, bookingStatus, checkedIn, 0, 100, sortBy, direction);
        if (manifest.passengers().totalElements() > 5000) {
            throw new BusinessRuleException("Manifest export is limited to 5,000 rows; add a flight or date filter");
        }
        List<AirlineBookingDtos.ManifestPassenger> rows = new ArrayList<>(manifest.passengers().content());
        for (int page = 1; page < manifest.passengers().totalPages(); page++) {
            rows.addAll(passengerManifest(search, flightId, segmentId, departureDate, bookingStatus, checkedIn,
                    page, 100, sortBy, direction).passengers().content());
        }
        // Check-in phase 4: the check-in columns; never any travel document data.
        StringBuilder csv = new StringBuilder("Passenger,Booking reference,Booking status,Flight,Origin,Destination,Departure,Checked in,Group,Seq.,Seat,Seat category,Seat price,Payment status,Baggage and services\r\n");
        rows.forEach(row -> csv.append(csv(row.passengerName())).append(',')
                .append(csv(row.bookingReference())).append(',').append(csv(String.valueOf(row.bookingStatus()))).append(',')
                .append(csv(row.flightNumber())).append(',').append(csv(row.fromIata())).append(',').append(csv(row.toIata())).append(',')
                .append(csv(row.departureTime().toString())).append(',')
                .append(csv(row.checkedIn() ? "Yes" : "No")).append(',')
                .append(csv(row.boardingGroup() == null ? "" : row.boardingGroup().toString())).append(',')
                .append(csv(row.boardingSequence() == null ? "" : row.boardingSequence().toString())).append(',')
                .append(csv(row.seatNumber() == null ? "Unassigned" : row.seatNumber())).append(',')
                .append(csv(row.seatCategory() == null ? "" : row.seatCategory().name())).append(',')
                .append(csv(row.seatPrice() == null ? "" : row.seatPrice().toPlainString())).append(',')
                .append(csv(row.paymentStatus() == null ? "" : row.paymentStatus().name())).append(',')
                .append(csv(row.baggageAndServices().stream().map(AirlineBookingDtos.AddonSnapshot::name).distinct().reduce((a,b)->a+"; "+b).orElse("")))
                .append("\r\n"));
        return csv.toString();
    }

    private static final java.util.regex.Pattern GATE = java.util.regex.Pattern.compile("[A-Z0-9]{1,8}");

    /**
     * Check-in phase 4 (D-CI-8): the departure gate of an own segment, shown on its boarding passes (read live, so passes
     * already issued show the new gate). Capital letters and digits, at most 8; blank or null clears it.
     */
    @Transactional
    public AirlineAdminDtos.GateResponse setGate(Long flightId, Long segmentId, String gate) {
        authorization.requireFlightSegmentAccess(segmentId);
        FlightSegment segment = flightSegmentRepository.findById(segmentId)
                .filter(found -> found.getFlight().getId().equals(flightId))
                .orElseThrow(() -> new ResourceNotFoundException("Flight segment", segmentId));
        String value = gate == null || gate.isBlank() ? null : gate.trim();
        if (value != null && !GATE.matcher(value).matches()) {
            throw new BusinessRuleException("[INVALID_GATE] The gate must be 1 to 8 capital letters or digits, for example B12.");
        }
        segment.setGate(value);
        return new AirlineAdminDtos.GateResponse(segment.getId(), value);
    }

    private void validateAircraftOwnership(Collection<Long> aircraftIds) {
        // Resolve ownership from persisted aircraft records rather than trusting submitted airline identifiers.
        aircraftIds.forEach(authorization::requireAircraftAccess);
    }

    private AirlineBookingDtos.BookingSummary bookingSummary(Booking booking, Long airlineId) {
        return bookingData(booking, airlineId).summary();
    }

    private BookingData bookingData(Booking booking, Long airlineId) {
        List<BookingFlight> allRows = bookingFlightRepository.findByBooking_Id(booking.getId());
        List<BookingFlight> ownRows = new ArrayList<>();
        List<AirlineBookingDtos.FlightLeg> legs = new ArrayList<>();
        Map<Long, PassengerAggregate> passengers = new LinkedHashMap<>();
        List<Passenger> bookingPassengers = passengerRepository.findByBooking_Id(booking.getId());
        boolean allRowsFullyOwned = !allRows.isEmpty();

        for (BookingFlight bookingFlight : allRows) {
            List<FlightSegment> allSegments = bookingFlight.getFlight().getSegments().stream()
                    .sorted(Comparator.comparing(FlightSegment::getSequenceNumber)).toList();
            List<FlightSegment> ownedSegments = allSegments.stream()
                    .filter(segment -> segment.getAirline().getId().equals(airlineId)).toList();
            if (ownedSegments.isEmpty()) {
                allRowsFullyOwned = false;
                continue;
            }
            ownRows.add(bookingFlight);
            if (ownedSegments.size() != allSegments.size()) allRowsFullyOwned = false;
            Set<Long> ownedSegmentIds = ownedSegments.stream().map(FlightSegment::getId).collect(java.util.stream.Collectors.toSet());
            List<BookingSeat> ownSeats = bookingSeatRepository.findByBookingFlight_Id(bookingFlight.getId()).stream()
                    .filter(seat -> seat.getStatus() != BookingSeatStatus.HELD)
                    .filter(seat -> seat.getFlightSegment() != null && ownedSegmentIds.contains(seat.getFlightSegment().getId())).toList();
            List<BookingAddon> addons = bookingAddonRepository.findByBookingFlight_Id(bookingFlight.getId());
            for (Passenger passenger : bookingPassengers) {
                PassengerAggregate aggregate = passengers.computeIfAbsent(passenger.getId(),
                        id -> new PassengerAggregate(passenger));
                aggregate.addFare(bookingFlight.getFare());
                aggregate.addons(addons, passenger.getId());
            }
            for (BookingSeat seat : ownSeats) {
                passengers.get(seat.getPassenger().getId()).addSeat(seat, bookingFlight.getFare());
            }
            List<AirlineBookingDtos.FlightSegment> segmentDtos = ownedSegments.stream().map(segment -> {
                List<BookingSeat> segmentSeats = ownSeats.stream()
                        .filter(seat -> seat.getFlightSegment().getId().equals(segment.getId())).toList();
                List<AirlineBookingDtos.Passenger> segmentPassengerDtos = bookingPassengers.stream()
                        .map(passenger -> passengerDto(passenger, segmentSeats.stream()
                                .filter(seat -> seat.getPassenger().getId().equals(passenger.getId())).toList(),
                                addons, bookingFlight.getFare())).toList();
                return new AirlineBookingDtos.FlightSegment(segment.getId(), segment.getSequenceNumber(), segment.getFlightNumber(),
                        segment.getAirline().getName(), airportDto(segment.getOriginAirport()), airportDto(segment.getDestinationAirport()),
                        segment.getDepartureTime(), segment.getArrivalTime(), segment.getAircraft().getModel(),
                        bookingPassengers.size(), segmentPassengerDtos);
            }).toList();
            boolean thisItineraryFullyOwned = ownedSegments.size() == allSegments.size();
            legs.add(new AirlineBookingDtos.FlightLeg(bookingFlight.getId(), bookingFlight.getFlight().getId(),
                    bookingFlight.getFare().getFareName(), thisItineraryFullyOwned ? bookingFlight.getPriceAtBooking() : null,
                    thisItineraryFullyOwned ? bookingFlight.getFare().getCurrency() : null, segmentDtos));
        }

        List<AirlineBookingDtos.Passenger> passengerDtos = passengers.values().stream()
                .map(PassengerAggregate::toDto).toList();
        boolean bookingWideAmountAllowed = allRowsFullyOwned && ownRows.size() == allRows.size();
        int passengerCount = (int) passengers.size();
        PaymentStatus paymentStatus = latestPaymentStatus(booking.getId());
        AirlineBookingDtos.BookingSummary summary = new AirlineBookingDtos.BookingSummary(booking.getId(),
                booking.getBookingReference(), booking.getCreatedAt(),
                booking.getUser().getFirstName() + " " + booking.getUser().getLastName(), booking.getStatus(), paymentStatus,
                passengerCount, bookingWideAmountAllowed ? booking.getTotalPrice() : null,
                bookingWideAmountAllowed ? booking.getCurrency() : null, bookingWideAmountAllowed, legs);
        return new BookingData(summary, passengerDtos, bookingWideAmountAllowed);
    }

    private AirlineBookingDtos.Passenger passengerDto(Passenger passenger, List<BookingSeat> seats,
            List<BookingAddon> addons, FlightFare fare) {
        List<AirlineBookingDtos.SeatAssignment> assignments = seats.stream().map(seat ->
                new AirlineBookingDtos.SeatAssignment(seat.getFlightSegment().getId(),
                        seat.getFlightSegment().getFlightNumber(), seat.getAircraftSeat().getSeatNumber(),
                        seat.getAircraftSeat().getSeatCategory(), seat.getSeatPrice())).toList();
        List<AirlineBookingDtos.AddonSnapshot> snapshots = addons.stream()
                .filter(addon -> addon.getPassenger() == null || addon.getPassenger().getId().equals(passenger.getId()))
                .map(this::addonSnapshot).toList();
        return new AirlineBookingDtos.Passenger(passenger.getId(), passenger.getFirstName(), passenger.getLastName(),
                assignments, Boolean.TRUE.equals(fare.getPersonalItemIncluded()), personalItemDimensions(fare), snapshots);
    }

    private AirlineBookingDtos.AddonSnapshot addonSnapshot(BookingAddon addon) {
        int quantity = addon.getQuantity() == null ? 1 : addon.getQuantity();
        return new AirlineBookingDtos.AddonSnapshot(addon.getAddon().getName(), addon.getAddon().getAddonType().name(),
                addon.getAddon().getBaggageWeightKg(), quantity, addon.getPriceAtBooking(),
                addon.getPriceAtBooking().multiply(BigDecimal.valueOf(quantity)));
    }

    private AirlineBookingDtos.PaymentInfo paymentInfo(Payment payment) {
        return new AirlineBookingDtos.PaymentInfo(payment.getStatus(), payment.getPaymentMethod(), payment.getAmount(),
                payment.getCurrency(), payment.getTransactionReference(), payment.getPaymentDate());
    }

    /** The ticket payment status; check-in payments (extras, V14) are not the booking's payment. */
    private PaymentStatus latestPaymentStatus(Long bookingId) {
        return paymentRepository.findByBooking_Id(bookingId).stream().filter(payment -> payment.getCheckinOrder() == null)
                .max(Comparator.comparing(Payment::getPaymentDate, Comparator.nullsFirst(Comparator.naturalOrder()))
                        .thenComparing(Payment::getId, Comparator.nullsFirst(Comparator.naturalOrder())))
                .map(Payment::getStatus).orElse(null);
    }

    private static AirlineBookingDtos.Airport airportDto(com.flightplatform.backend.entity.Airport airport) {
        return new AirlineBookingDtos.Airport(airport.getIataCode(), airport.getCity(), airport.getName());
    }

    private static String personalItemDimensions(FlightFare fare) {
        if (!Boolean.TRUE.equals(fare.getPersonalItemIncluded())) return null;
        return fare.getPersonalItemLengthCm() + " × " + fare.getPersonalItemWidthCm() + " × " + fare.getPersonalItemHeightCm() + " cm";
    }

    private void validateManifestOwnership(Long flightId, Long segmentId) {
        if (flightId != null) authorization.requireFlightReadAccess(flightId); // DA-6; rows stay limited to own segments
        if (segmentId != null) {
            authorization.requireFlightSegmentAccess(segmentId);
            if (flightId != null && flightSegmentRepository.findById(segmentId)
                    .filter(segment -> segment.getFlight().getId().equals(flightId)).isEmpty()) {
                throw new ResourceNotFoundException("Flight segment", segmentId);
            }
        }
    }

    private static String normalizedSearch(String value) {
        return value == null || value.isBlank() ? null : value.trim().toLowerCase(Locale.ROOT);
    }

    private static String normalizedCode(String value) {
        return value == null || value.isBlank() ? null : value.trim().toUpperCase(Locale.ROOT);
    }

    private static String csv(String value) {
        if (value == null) return "\"\"";
        String safe = value;
        if (!safe.isEmpty() && "=+-@".indexOf(safe.charAt(0)) >= 0) safe = "'" + safe;
        return "\"" + safe.replace("\"", "\"\"") + "\"";
    }

    private record BookingData(AirlineBookingDtos.BookingSummary summary,
                               List<AirlineBookingDtos.Passenger> passengers,
                               boolean bookingWideAmountAllowed) { }

    private final class PassengerAggregate {
        private final Passenger passenger;
        private final Map<Long, AirlineBookingDtos.SeatAssignment> seats = new LinkedHashMap<>();
        private final Map<Long, AirlineBookingDtos.AddonSnapshot> addons = new LinkedHashMap<>();
        private boolean personalItemIncluded;
        private String dimensions;

        private PassengerAggregate(Passenger passenger) { this.passenger = passenger; }
        private void addFare(FlightFare fare) {
            if (Boolean.TRUE.equals(fare.getPersonalItemIncluded())) {
                personalItemIncluded = true;
                dimensions = personalItemDimensions(fare);
            }
        }
        private void addSeat(BookingSeat seat, FlightFare fare) {
            seats.put(seat.getFlightSegment().getId(), new AirlineBookingDtos.SeatAssignment(
                    seat.getFlightSegment().getId(), seat.getFlightSegment().getFlightNumber(),
                    seat.getAircraftSeat().getSeatNumber(), seat.getAircraftSeat().getSeatCategory(), seat.getSeatPrice()));
            if (Boolean.TRUE.equals(fare.getPersonalItemIncluded())) {
                personalItemIncluded = true;
                dimensions = personalItemDimensions(fare);
            }
        }
        private void addons(List<BookingAddon> rows, Long passengerId) {
            rows.stream().filter(row -> row.getPassenger() == null || row.getPassenger().getId().equals(passengerId))
                    .forEach(row -> addons.putIfAbsent(row.getId(), addonSnapshot(row)));
        }
        private AirlineBookingDtos.Passenger toDto() {
            return new AirlineBookingDtos.Passenger(passenger.getId(), passenger.getFirstName(), passenger.getLastName(),
                    List.copyOf(seats.values()), personalItemIncluded, dimensions, List.copyOf(addons.values()));
        }
    }

    /**
     * A-18 (DA-6): in a mixed itinerary the owner may change the price and its own legs, but a leg operated by
     * another airline must be sent back unchanged; it keeps its operating airline.
     */
    private static FlightDtos.Request keepForeignSegments(Flight existing, FlightDtos.Request request, Long airlineId) {
        List<FlightSegment> current = existing.getSegments();
        if (current.stream().allMatch(segment -> airlineId.equals(segment.getAirline().getId()))) return request;
        List<FlightDtos.SegmentRequest> segments = new java.util.ArrayList<>(request.segments());
        for (int i = 0; i < current.size(); i++) {
            FlightSegment foreign = current.get(i);
            if (airlineId.equals(foreign.getAirline().getId())) continue;
            FlightDtos.SegmentRequest sent = i < segments.size() ? segments.get(i) : null;
            if (sent == null || !foreign.getAircraft().getId().equals(sent.aircraftId())
                    || !foreign.getOriginAirport().getId().equals(sent.originAirportId())
                    || !foreign.getDestinationAirport().getId().equals(sent.destinationAirportId())
                    || !foreign.getFlightNumber().equals(sent.flightNumber() == null ? null : sent.flightNumber().trim())
                    || !foreign.getDepartureTime().equals(sent.departureTime()) || !foreign.getArrivalTime().equals(sent.arrivalTime())) {
                throw new BusinessRuleException("Segments operated by another airline cannot be changed");
            }
            segments.set(i, new FlightDtos.SegmentRequest(sent.sequenceNumber(), foreign.getAirline().getId(), sent.aircraftId(),
                    sent.originAirportId(), sent.destinationAirportId(), sent.flightNumber(), sent.departureTime(), sent.arrivalTime()));
        }
        return new FlightDtos.Request(request.airlineId(), request.aircraftId(), request.originAirportId(), request.destinationAirportId(),
                request.flightNumber(), request.departureTime(), request.arrivalTime(), request.numberOfStops(), request.status(), segments);
    }

    private static FlightDtos.Request toFlightRequest(Long airlineId, AirlineAdminDtos.FlightRequest request,
                                                       FlightStatus existingStatus) {
        List<FlightDtos.SegmentRequest> segments = new java.util.ArrayList<>();
        for (int i = 0; i < request.segments().size(); i++) {
            AirlineAdminDtos.SegmentRequest segment = request.segments().get(i);
            segments.add(new FlightDtos.SegmentRequest(i + 1, airlineId, segment.aircraftId(),
                    segment.originAirportId(), segment.destinationAirportId(), segment.flightNumber(),
                    segment.departureTime(), segment.arrivalTime()));
        }
        FlightDtos.SegmentRequest first = segments.getFirst();
        FlightDtos.SegmentRequest last = segments.getLast();
        return new FlightDtos.Request(airlineId, first.aircraftId(), first.originAirportId(),
                last.destinationAirportId(), first.flightNumber(), first.departureTime(), last.arrivalTime(),
                segments.size() - 1, existingStatus == null ? FlightStatus.SCHEDULED : existingStatus, segments);
    }

    private static FlightFare baseFare(AirlineAdminDtos.FlightRequest request) {
        FlightFare fare = new FlightFare();
        fare.setFareName("Base ticket");
        fare.setPrice(request.basePrice());
        fare.setCurrency(request.currency() == null ? "EUR" : request.currency());
        fare.setPersonalItemIncluded(true);
        fare.setCabinBagIncluded(false);
        fare.setCheckedBagsIncluded(0);
        fare.setChangesAllowed(false);
        fare.setRefundAllowed(false);
        return fare;
    }
}
