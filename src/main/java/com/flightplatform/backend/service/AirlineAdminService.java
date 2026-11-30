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
import com.flightplatform.backend.entity.Booking;
import com.flightplatform.backend.entity.BookingFlight;
import com.flightplatform.backend.entity.BookingSeat;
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

    public List<FlightDtos.DetailsResponse> flights(String search, String origin, String destination,
                                                     LocalDate date, FlightStatus status) {
        Long airlineId = authorization.currentAirlineId();
        String term = search == null ? "" : search.trim().toLowerCase(Locale.ROOT);
        String from = origin == null ? "" : origin.trim().toUpperCase(Locale.ROOT);
        String to = destination == null ? "" : destination.trim().toUpperCase(Locale.ROOT);
        return flightRepository.findByAirline_IdOrderByDepartureTimeAsc(airlineId).stream()
                .map(flight -> flightService.getById(flight.getId()))
                .filter(flight -> status == null || flight.getStatus() == status)
                .filter(flight -> from.isEmpty() || flight.getOriginAirport().getIataCode().equalsIgnoreCase(from))
                .filter(flight -> to.isEmpty() || flight.getDestinationAirport().getIataCode().equalsIgnoreCase(to))
                .filter(flight -> date == null || flight.getDepartureTime().toLocalDate().equals(date))
                .filter(flight -> term.isEmpty() || flight.getFlightNumber().toLowerCase(Locale.ROOT).contains(term)
                        || flight.getOriginAirport().getIataCode().toLowerCase(Locale.ROOT).contains(term)
                        || flight.getDestinationAirport().getIataCode().toLowerCase(Locale.ROOT).contains(term)
                        || flight.getSegments().stream().anyMatch(segment -> segment.getFlightNumber().toLowerCase(Locale.ROOT).contains(term)))
                .map(DtoMapper::flightDetails).toList();
    }

    public FlightDtos.DetailsResponse flight(Long id) {
        authorization.requireFlightAccess(id);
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
        FlightDtos.Request flightRequest = toFlightRequest(airlineId, request, existing.getStatus());
        validateAircraftOwnership(flightRequest.segments().stream().map(FlightDtos.SegmentRequest::aircraftId).toList());
        flightService.update(id, EntityMapper.flight(flightRequest));

        FlightFare fare = fareService.getByFlight(id).stream().filter(FlightFare::isBaseTicket).findFirst().orElse(null);
        var incoming = baseFare(request);
        if (fare == null) fareService.create(id, incoming);
        else if (fare.getPrice().compareTo(incoming.getPrice()) != 0
                || !fare.getCurrency().equalsIgnoreCase(incoming.getCurrency())) {
            incoming.setId(fare.getId());
            fareService.update(fare.getId(), incoming);
        }
        return DtoMapper.flightDetails(flightService.getById(id));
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
        List<Flight> airlineFlights = flightRepository.findByAirline_IdOrderByDepartureTimeAsc(airlineId);
        List<AirlineAdminDtos.AircraftSummary> rows = aircraftService.getByAirline(airlineId).stream()
                .filter(item -> modelFilter.isEmpty() || item.getModel().toLowerCase(Locale.ROOT).contains(modelFilter))
                .filter(item -> term.isEmpty() || item.getModel().toLowerCase(Locale.ROOT).contains(term)
                        || item.getRegistrationNumber().toLowerCase(Locale.ROOT).contains(term))
                .map(item -> new AirlineAdminDtos.AircraftSummary(DtoMapper.aircraft(item),
                        aircraftSeatRepository.countByAircraft_Id(item.getId()),
                        countAircraftFlights(airlineFlights, item.getId())))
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
        List<Flight> airlineFlights = flightRepository.findByAirline_IdOrderByDepartureTimeAsc(authorization.currentAirlineId());
        return new AirlineAdminDtos.AircraftDetails(DtoMapper.aircraft(aircraft), seatDtos,
                countAircraftFlights(airlineFlights, id), counts);
    }

    @Transactional
    public AirlineAdminDtos.AircraftDetails createAircraft(AirlineAdminDtos.AircraftRequest request) {
        Long airlineId = authorization.currentAirlineId();
        Aircraft created = aircraftService.create(EntityMapper.aircraft(new com.flightplatform.backend.dto.AircraftDtos.Request(
                airlineId, request.model(), request.registrationNumber(), request.totalSeats(), request.aisleAfterColumns())));
        return aircraftDetails(created.getId());
    }

    @Transactional
    public AirlineAdminDtos.AircraftDetails updateAircraft(Long id, AirlineAdminDtos.AircraftRequest request) {
        authorization.requireAircraftAccess(id);
        Long airlineId = authorization.currentAirlineId();
        Aircraft updated = aircraftService.update(id, EntityMapper.aircraft(new com.flightplatform.backend.dto.AircraftDtos.Request(
                airlineId, request.model(), request.registrationNumber(), request.totalSeats(), request.aisleAfterColumns())));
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
        authorization.requireFlightAccess(flightId);
        Flight flight = flightService.getById(flightId);
        var segment = flight.getSegments().stream().filter(item -> item.getId().equals(segmentId)).findFirst()
                .orElseThrow(() -> new ResourceNotFoundException("Flight segment", segmentId));
        authorization.requireFlightSegmentAccess(segmentId);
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

    public List<AirlinePricingDtos.AddonPrice> addonPrices() {
        Long airlineId = authorization.currentAirlineId();
        return flightAddonPriceRepository.findByFlight_Airline_Id(airlineId).stream().map(offer -> {
            Addon addon = offer.getAddon();
            return new AirlinePricingDtos.AddonPrice(offer.getFlight().getId(), addon.getId(), addon.getName(),
                    addon.getDescription(), addon.getAddonType(), addon.getBaggageWeightKg(), offer.getPrice(), offer.getCurrency());
        }).toList();
    }

    @Transactional
    public FlightAddonPriceDtos.Response updateAddonPrice(Long flightId, Long addonId,
            AirlinePricingDtos.AddonPriceRequest request) {
        authorization.requireFlightAccess(flightId);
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
        if (!flightAddonPriceRepository.existsByFlight_IdAndAddon_Id(flightId, addonId)) {
            throw new ResourceNotFoundException("Flight add-on price", addonId);
        }
        flightAddonPriceRepository.deleteByFlight_IdAndAddon_Id(flightId, addonId);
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
                addon.getAddonType(), addon.getBaggageWeightKg(), offer.getPrice(), offer.getCurrency());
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
            LocalDate departureDate, BookingStatus bookingStatus, int page, int size, String sortBy, String direction) {
        Long airlineId = authorization.currentAirlineId();
        validateManifestOwnership(flightId, segmentId);
        int safePage = Math.max(0, page);
        int safeSize = Math.min(100, Math.max(1, size));
        String sortProperty = switch (sortBy == null ? "" : sortBy.toLowerCase(Locale.ROOT)) {
            case "seat", "seatnumber" -> "aircraftSeat.seatNumber";
            case "departure" -> "flightSegment.departureTime";
            default -> "passenger.lastName";
        };
        Sort.Direction sortDirection = "desc".equalsIgnoreCase(direction) ? Sort.Direction.DESC : Sort.Direction.ASC;
        LocalDateTime from = departureDate == null ? null : departureDate.atStartOfDay();
        LocalDateTime to = departureDate == null ? null : departureDate.plusDays(1).atStartOfDay();
        Page<BookingSeat> result = bookingSeatRepository.findManifestForAirline(airlineId, normalizedSearch(search),
                flightId, segmentId, from, to, bookingStatus,
                PageRequest.of(safePage, safeSize, sortDirection, sortProperty));
        Map<Long, List<BookingAddon>> addonRows = new LinkedHashMap<>();
        List<AirlineBookingDtos.ManifestPassenger> content = result.getContent().stream().map(seat -> {
            BookingFlight bookingFlight = seat.getBookingFlight();
            List<BookingAddon> allAddons = addonRows.computeIfAbsent(bookingFlight.getId(), bookingAddonRepository::findByBookingFlight_Id);
            List<AirlineBookingDtos.AddonSnapshot> baggage = allAddons.stream()
                    .filter(addon -> addon.getPassenger() == null || addon.getPassenger().getId().equals(seat.getPassenger().getId()))
                    .map(this::addonSnapshot).toList();
            FlightSegment segment = seat.getFlightSegment();
            return new AirlineBookingDtos.ManifestPassenger(
                    seat.getPassenger().getFirstName() + " " + seat.getPassenger().getLastName(),
                    bookingFlight.getBooking().getBookingReference(), bookingFlight.getBooking().getStatus(),
                    seat.getFlight().getId(), segment.getId(), segment.getFlightNumber(),
                    segment.getOriginAirport().getIataCode(), segment.getDestinationAirport().getIataCode(),
                    segment.getDepartureTime(), seat.getAircraftSeat().getSeatNumber(), seat.getAircraftSeat().getSeatCategory(),
                    seat.getSeatPrice(), latestPaymentStatus(bookingFlight.getBooking().getId()),
                    Boolean.TRUE.equals(bookingFlight.getFare().getPersonalItemIncluded()),
                    personalItemDimensions(bookingFlight.getFare()), baggage);
        }).toList();
        return new AirlineBookingDtos.PassengerManifest(new AirlineBookingDtos.PageResponse<>(content,
                result.getTotalElements(), result.getTotalPages(), safePage, safeSize));
    }

    public String passengerManifestCsv(String search, Long flightId, Long segmentId, LocalDate departureDate,
            BookingStatus bookingStatus, String sortBy, String direction) {
        AirlineBookingDtos.PassengerManifest manifest = passengerManifest(search, flightId, segmentId,
                departureDate, bookingStatus, 0, 100, sortBy, direction);
        if (manifest.passengers().totalElements() > 5000) {
            throw new BusinessRuleException("Manifest export is limited to 5,000 rows; add a flight or date filter");
        }
        List<AirlineBookingDtos.ManifestPassenger> rows = new ArrayList<>(manifest.passengers().content());
        for (int page = 1; page < manifest.passengers().totalPages(); page++) {
            rows.addAll(passengerManifest(search, flightId, segmentId, departureDate, bookingStatus,
                    page, 100, sortBy, direction).passengers().content());
        }
        StringBuilder csv = new StringBuilder("Passenger,Booking reference,Booking status,Flight,Origin,Destination,Departure,Seat,Seat category,Seat price,Payment status,Baggage and services\r\n");
        rows.forEach(row -> csv.append(csv(row.passengerName())).append(',')
                .append(csv(row.bookingReference())).append(',').append(csv(String.valueOf(row.bookingStatus()))).append(',')
                .append(csv(row.flightNumber())).append(',').append(csv(row.fromIata())).append(',').append(csv(row.toIata())).append(',')
                .append(csv(row.departureTime().toString())).append(',').append(csv(row.seatNumber())).append(',')
                .append(csv(row.seatCategory() == null ? "" : row.seatCategory().name())).append(',')
                .append(csv(row.seatPrice() == null ? "" : row.seatPrice().toPlainString())).append(',')
                .append(csv(row.paymentStatus() == null ? "" : row.paymentStatus().name())).append(',')
                .append(csv(row.baggageAndServices().stream().map(AirlineBookingDtos.AddonSnapshot::name).distinct().reduce((a,b)->a+"; "+b).orElse("")))
                .append("\r\n"));
        return csv.toString();
    }

    private void validateAircraftOwnership(Collection<Long> aircraftIds) {
        // Resolve ownership from persisted aircraft records rather than trusting submitted airline identifiers.
        aircraftIds.forEach(authorization::requireAircraftAccess);
    }

    private static long countAircraftFlights(List<Flight> flights, Long aircraftId) {
        return flights.stream().filter(flight -> flight.getAircraft().getId().equals(aircraftId)
                || flight.getSegments().stream().anyMatch(segment -> segment.getAircraft().getId().equals(aircraftId))).count();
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

    private PaymentStatus latestPaymentStatus(Long bookingId) {
        return paymentRepository.findByBooking_Id(bookingId).stream()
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
        if (flightId != null) authorization.requireFlightAccess(flightId);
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
