package com.flightplatform.backend.service;

import com.flightplatform.backend.dto.FlightSearchDtos;
import com.flightplatform.backend.dto.FlightSearchDtos.*;
import com.flightplatform.backend.dto.FlightCalendarDtos;
import com.flightplatform.backend.dto.PageResponse;
import com.flightplatform.backend.dto.ServiceDtos;
import com.flightplatform.backend.entity.*;
import com.flightplatform.backend.exception.BusinessRuleException;
import com.flightplatform.backend.exception.ResourceNotFoundException;
import com.flightplatform.backend.repository.*;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.math.BigDecimal;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.YearMonth;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class FlightSearchService {
    private static final String BEST_VALUE_FORMULA = "score = 0.50 × normalized price + 0.30 × normalized duration + 0.20 × normalized stops; lower is better; ties break by price, duration, stops, departure, then itinerary ID";
    private static final List<FlightStatus> BOOKABLE_STATUSES = List.of(FlightStatus.SCHEDULED, FlightStatus.DELAYED);
    private static final List<BookingStatus> INACTIVE_BOOKING_STATUSES = List.of(BookingStatus.CANCELLED, BookingStatus.EXPIRED);

    private final FlightRepository flightRepository;
    private final FlightFareRepository fareRepository;
    private final FlightServiceRepository flightServiceRepository;
    private final ServiceRepository serviceRepository;
    private final AddonRepository addonRepository;
    private final AircraftSeatRepository aircraftSeatRepository;
    private final BookingSeatRepository bookingSeatRepository;

    public SearchResponse search(Criteria criteria) {
        validate(criteria);
        int passengers = criteria.passengers() == null ? 1 : criteria.passengers();
        List<Flight> flights = findSearchCandidates(criteria);
        List<ItineraryResponse> allBookable = mapBookable(flights, passengers, criteria.cabinClass());
        SearchFacets facets = facets(allBookable);
        List<ItineraryResponse> sorted = filterAndSort(allBookable, criteria);
        PageResponse<ItineraryResponse> outbound = page(sorted, criteria.page(), criteria.size());
        PageResponse<ItineraryResponse> returns = null;
        if (criteria.returnDate() != null) {
            Criteria returnCriteria = new Criteria(criteria.destination(), criteria.origin(), criteria.returnDate(), null,
                    criteria.passengers(), criteria.cabinClass(), criteria.minPrice(), criteria.maxPrice(),
                    criteria.minDurationMinutes(), criteria.maxDurationMinutes(), criteria.numberOfStops(), criteria.stops(),
                    criteria.airlineId(), criteria.departureTimeRange(), criteria.arrivalTimeRange(), criteria.maxLayoverMinutes(), criteria.baggageIncluded(),
                    criteria.sortBy(), criteria.page(), criteria.size());
            List<Flight> returnFlights = findSearchCandidates(returnCriteria);
            List<ItineraryResponse> returnBookable = mapBookable(returnFlights, passengers, criteria.cabinClass())
                    .stream().map(item -> filterItem(item, returnCriteria)).filter(Objects::nonNull).toList();
            returns = page(sort(returnBookable, criteria.sortBy()), criteria.page(), criteria.size());
        }
        return new SearchResponse(outbound, returns, facets, recommendations(sorted));
    }

    /** Returns all eligible, filtered outbound candidates for ranking services; reuses the public search rules. */
    public List<ItineraryResponse> searchAll(Criteria criteria) {
        validate(criteria);
        List<ItineraryResponse> bookable = mapBookable(findSearchCandidates(criteria),
                criteria.passengers() == null ? 1 : criteria.passengers(), criteria.cabinClass());
        return filterAndSort(bookable, criteria);
    }

    public FlightCalendarDtos.CalendarResponse calendar(String origin, String destination, YearMonth month,
                                                         int passengers, CabinClass cabinClass) {
        validateRouteAndPassengers(origin, destination, passengers);
        if (month == null) throw new BusinessRuleException("Calendar month is required");
        LocalDate from = month.atDay(1), to = month.plusMonths(1).atDay(1);
        List<Flight> flights = flightRepository.findSearchCandidatesInRange(origin.trim().toUpperCase(),
                destination.trim().toUpperCase(), from.atStartOfDay(), to.atStartOfDay(), BOOKABLE_STATUSES);
        Map<LocalDate, List<ItineraryResponse>> byDate = mapBookable(flights, passengers, cabinClass).stream()
                .collect(Collectors.groupingBy(item -> item.departureTime().toLocalDate()));
        List<FlightCalendarDtos.DayPrice> days = new ArrayList<>();
        for (LocalDate date = from; date.isBefore(to); date = date.plusDays(1)) {
            List<ItineraryResponse> items = byDate.getOrDefault(date, List.of());
            ItineraryResponse cheapest = items.stream().min(Comparator.comparing(ItineraryResponse::lowestPricePerPassenger)
                    .thenComparing(ItineraryResponse::itineraryId)).orElse(null);
            days.add(new FlightCalendarDtos.DayPrice(date, cheapest == null ? null : cheapest.lowestPricePerPassenger(),
                    cheapest == null ? null : cheapest.currency(), items.size()));
        }
        LocalDate cheapestDate = days.stream().filter(day -> day.cheapestPrice() != null)
                .min(Comparator.comparing(FlightCalendarDtos.DayPrice::cheapestPrice).thenComparing(FlightCalendarDtos.DayPrice::date))
                .map(FlightCalendarDtos.DayPrice::date).orElse(null);
        return new FlightCalendarDtos.CalendarResponse(origin.toUpperCase(), destination.toUpperCase(), month,
                passengers, cabinClass == null ? null : cabinClass.name(), cheapestDate, days);
    }

    public FlightCalendarDtos.AlternativesResponse alternatives(String origin, String destination, LocalDate requestedDate,
                                                                 int passengers, CabinClass cabinClass, int windowDays) {
        validateRouteAndPassengers(origin, destination, passengers);
        if (requestedDate == null || requestedDate.isBefore(LocalDate.now())) throw new BusinessRuleException("A current or future departure date is required");
        if (windowDays < 1 || windowDays > 31) throw new BusinessRuleException("Alternative date window must be between 1 and 31 days");
        LocalDate from = requestedDate.minusDays(windowDays).isBefore(LocalDate.now()) ? LocalDate.now() : requestedDate.minusDays(windowDays);
        LocalDate toExclusive = requestedDate.plusDays(windowDays + 1L);
        List<Flight> flights = flightRepository.findSearchCandidatesInRange(origin.trim().toUpperCase(),
                destination.trim().toUpperCase(), from.atStartOfDay(), toExclusive.atStartOfDay(), BOOKABLE_STATUSES);
        Map<LocalDate, List<ItineraryResponse>> byDate = mapBookable(flights, passengers, cabinClass).stream()
                .filter(item -> !item.departureTime().toLocalDate().equals(requestedDate))
                .collect(Collectors.groupingBy(item -> item.departureTime().toLocalDate()));
        List<FlightCalendarDtos.AlternativeDate> days = byDate.entrySet().stream().map(entry -> {
            List<ItineraryResponse> itineraries = entry.getValue().stream()
                    .sorted(Comparator.comparing(ItineraryResponse::departureTime).thenComparing(ItineraryResponse::itineraryId))
                    .toList();
            ItineraryResponse cheapest = itineraries.stream().min(Comparator.comparing(ItineraryResponse::lowestPricePerPassenger)
                    .thenComparing(ItineraryResponse::itineraryId)).orElseThrow();
            return new FlightCalendarDtos.AlternativeDate(entry.getKey(), cheapest.lowestPricePerPassenger(), cheapest.currency(),
                    itineraries.size(), itineraries);
        }).sorted(Comparator.comparingLong((FlightCalendarDtos.AlternativeDate d) -> Math.abs(java.time.temporal.ChronoUnit.DAYS.between(requestedDate, d.date())))
                .thenComparing(FlightCalendarDtos.AlternativeDate::date)).toList();
        return new FlightCalendarDtos.AlternativesResponse(origin.toUpperCase(), destination.toUpperCase(), requestedDate, passengers, days);
    }

    private List<Flight> findSearchCandidates(Criteria criteria) {
        return flightRepository.findSearchCandidates(criteria.origin().trim().toUpperCase(),
                criteria.destination().trim().toUpperCase(), criteria.departureDate().atStartOfDay(),
                criteria.departureDate().plusDays(1).atStartOfDay(), BOOKABLE_STATUSES);
    }

    private List<ItineraryResponse> filterAndSort(List<ItineraryResponse> candidates, Criteria criteria) {
        return sort(candidates.stream().map(item -> filterItem(item, criteria))
                .filter(Objects::nonNull).toList(), criteria.sortBy());
    }

    public ItineraryResponse getBookableItinerary(Long id, int passengers, CabinClass cabinClass) {
        Flight flight = flightRepository.findSearchDetailsByIdIn(List.of(id)).stream().findFirst()
                .orElseThrow(() -> new ResourceNotFoundException("Flight", id));
        validatePassengerCount(passengers);
        return mapBookable(List.of(flight), passengers, cabinClass).stream().findFirst()
                .orElseThrow(() -> new BusinessRuleException("Itinerary is incomplete, unavailable, or has no bookable fare/seats"));
    }

    public ComparisonResponse compare(List<Long> ids, int passengers, CabinClass cabinClass) {
        validatePassengerCount(passengers);
        if (ids == null || ids.size() < 2 || ids.size() > 4 || ids.stream().anyMatch(Objects::isNull)) {
            throw new BusinessRuleException("Compare between two and four itinerary IDs");
        }
        if (new HashSet<>(ids).size() != ids.size()) throw new BusinessRuleException("Comparison itinerary IDs must be unique");
        Map<Long, Flight> found = flightRepository.findSearchDetailsByIdIn(ids).stream()
                .collect(Collectors.toMap(Flight::getId, Function.identity()));
        if (found.size() != ids.size()) {
            Long missingId = ids.stream().filter(id -> !found.containsKey(id)).findFirst().orElseThrow();
            throw new ResourceNotFoundException("Flight", missingId);
        }
        List<ItineraryResponse> results = mapBookable(ids.stream().map(found::get).toList(), passengers, cabinClass);
        if (results.size() != ids.size()) throw new BusinessRuleException("Every compared itinerary must be complete, available, and have bookable fares and seats");
        return new ComparisonResponse(results, "Prices are database fare prices per passenger and for all requested passengers; baggage and included services are returned per fare.");
    }

    private List<ItineraryResponse> mapBookable(List<Flight> flights, int passengers, CabinClass requestedCabin) {
        if (flights.isEmpty()) return List.of();
        List<Long> flightIds = flights.stream().map(Flight::getId).toList();
        List<FlightFare> fares = fareRepository.findByFlight_IdIn(flightIds);
        Map<Long, List<FlightFare>> faresByFlight = fares.stream().collect(Collectors.groupingBy(f -> f.getFlight().getId()));
        Map<Long, List<com.flightplatform.backend.entity.Service>> linkedServicesByFlight = flightServiceRepository.findByFlight_IdIn(flightIds).stream()
                .collect(Collectors.groupingBy(fs -> fs.getFlight().getId(), Collectors.mapping(fs -> {
                    return fs.getService();
                }, Collectors.toList())));
        List<com.flightplatform.backend.entity.Service> globalServices = serviceRepository.findByAirlineIsNullOrderByNameAsc();
        Set<String> paidAddonNames = addonRepository.findAll().stream().map(addon -> addon.getName().trim().toLowerCase(Locale.ROOT))
                .collect(Collectors.toSet());
        paidAddonNames.add("seat selection"); // Seat charges are represented by the aircraft seat map.
        List<Long> operatingAirlineIds = flights.stream().flatMap(f -> f.getSegments().stream())
                .map(segment -> segment.getAirline().getId()).distinct().toList();
        Map<Long, List<com.flightplatform.backend.entity.Service>> privateServicesByAirline = operatingAirlineIds.isEmpty()
                ? Map.of()
                : serviceRepository.findByAirline_IdInOrderByNameAsc(operatingAirlineIds).stream()
                    .collect(Collectors.groupingBy(service -> service.getAirline().getId()));
        List<FlightSegment> segments = flights.stream().flatMap(f -> f.getSegments().stream()).toList();
        List<Long> aircraftIds = segments.stream().map(s -> s.getAircraft().getId()).distinct().toList();
        List<Long> segmentIds = segments.stream().map(FlightSegment::getId).toList();
        Map<Long, Map<CabinClass, Integer>> seatCounts = new HashMap<>();
        aircraftSeatRepository.findByAircraft_IdIn(aircraftIds).forEach(seat -> seatCounts
                .computeIfAbsent(seat.getAircraft().getId(), ignored -> new EnumMap<>(CabinClass.class))
                .merge(seat.getCabinClass(), 1, Integer::sum));
        Map<Long, Map<CabinClass, Integer>> occupancy = new HashMap<>();
        if (!segmentIds.isEmpty()) bookingSeatRepository.countActiveSeatsBySegment(segmentIds,
                INACTIVE_BOOKING_STATUSES, BookingStatus.PENDING, LocalDateTime.now()).forEach(row -> occupancy
                .computeIfAbsent(row.getSegmentId(), ignored -> new EnumMap<>(CabinClass.class))
                .put(row.getCabinClass(), Math.toIntExact(row.getOccupiedSeats())));

        List<ItineraryResponse> results = new ArrayList<>();
        for (Flight flight : flights) {
            if (!BOOKABLE_STATUSES.contains(flight.getStatus()) || !validItinerary(flight)
                    || AirportTime.toInstant(flight.getDepartureTime(), flight.getOriginAirport()).isBefore(java.time.Instant.now())) continue;
            List<CabinAvailability> cabins = availableCabins(flight.getSegments(), seatCounts, occupancy);
            int totalSeats = flight.getSegments().stream().mapToInt(segment -> availableSeats(segment, null, seatCounts, occupancy)).min().orElse(0);
            int chosenSeats = requestedCabin == null ? totalSeats : cabins.stream().filter(c -> c.cabinClass() == requestedCabin)
                    .mapToInt(CabinAvailability::availableSeats).findFirst().orElse(0);
            if (chosenSeats < passengers) continue;
            List<FlightFare> allFlightFares = faresByFlight.getOrDefault(flight.getId(), List.of()).stream()
                    .filter(this::validFare).toList();
            List<FlightFare> markedBaseFares = allFlightFares.stream().filter(FlightFare::isBaseTicket).toList();
            List<FlightFare> flightFares = markedBaseFares.isEmpty()
                    ? allFlightFares.stream().min(Comparator.comparing(FlightFare::getPrice)
                            .thenComparing(FlightFare::getId)).stream().toList()
                    : markedBaseFares;
            if (flightFares.isEmpty()) continue;
            Map<Long, List<ServiceDtos.Response>> servicesByAirlineForFlight = new HashMap<>();
            for (FlightSegment segment : flight.getSegments()) {
                servicesByAirlineForFlight.computeIfAbsent(segment.getAirline().getId(), airlineId ->
                        resolveServices(airlineId, globalServices, privateServicesByAirline.getOrDefault(airlineId, List.of()),
                                linkedServicesByFlight.getOrDefault(flight.getId(), List.of()), paidAddonNames));
            }
            LinkedHashMap<Long, ServiceDtos.Response> uniqueItineraryServices = new LinkedHashMap<>();
            flight.getSegments().forEach(segment -> servicesByAirlineForFlight.get(segment.getAirline().getId())
                    .forEach(service -> uniqueItineraryServices.putIfAbsent(service.id(), service)));
            List<ServiceDtos.Response> itineraryServices = List.copyOf(uniqueItineraryServices.values());
            List<FareOption> options = flightFares.stream().sorted(Comparator.comparing(FlightFare::getPrice).thenComparing(FlightFare::getFareName))
                    .map(f -> fareOption(f, passengers, itineraryServices)).toList();
            FareOption cheapest = options.getFirst();
            List<SegmentResponse> segmentResponses = segmentResponses(flight.getSegments(), servicesByAirlineForFlight);
            List<LayoverResponse> layovers = layovers(flight.getSegments());
            FlightSegment first = flight.getSegments().getFirst();
            FlightSegment last = flight.getSegments().getLast();
            results.add(new ItineraryResponse(flight.getId(), airline(first.getAirline()), null,
                    airport(first.getOriginAirport()), airport(last.getDestinationAirport()), first.getDepartureTime(), last.getArrivalTime(),
                    AirportTime.durationMinutes(first.getDepartureTime(), first.getOriginAirport(), last.getArrivalTime(), last.getDestinationAirport()), flight.getSegments().size() - 1,
                    flight.getStatus().name(), segmentResponses, layovers, options, cheapest.pricePerPassenger(),
                    cheapest.totalPrice(), cheapest.currency(), passengers, chosenSeats, cabins));
        }
        return results;
    }

    private ItineraryResponse filterItem(ItineraryResponse item, Criteria criteria) {
        if (!matchesNonFareFilters(item, criteria)) return null;
        List<FareOption> matchingFares = item.fares().stream().filter(fare ->
                (criteria.minPrice() == null || fare.pricePerPassenger().compareTo(criteria.minPrice()) >= 0)
                        && (criteria.maxPrice() == null || fare.pricePerPassenger().compareTo(criteria.maxPrice()) <= 0)
                        && (criteria.baggageIncluded() == null || baggageIncluded(fare) == criteria.baggageIncluded()))
                .toList();
        if (matchingFares.isEmpty()) return null;
        FareOption cheapest = matchingFares.stream().min(Comparator.comparing(FareOption::pricePerPassenger)
                .thenComparing(FareOption::fareId)).orElseThrow();
        return new ItineraryResponse(item.itineraryId(), item.airline(), item.airlineLogoUrl(), item.origin(), item.destination(),
                item.departureTime(), item.arrivalTime(), item.totalDurationMinutes(), item.numberOfStops(), item.status(),
                item.segments(), item.layovers(), matchingFares, cheapest.pricePerPassenger(), cheapest.totalPrice(),
                cheapest.currency(), item.passengerCount(), item.availableSeats(), item.cabinAvailability());
    }

    private boolean matchesNonFareFilters(ItineraryResponse item, Criteria criteria) {
        if (criteria.airlineId() != null && item.segments().stream().noneMatch(s -> s.airline().id().equals(criteria.airlineId()))) return false;
        if (criteria.numberOfStops() != null && item.numberOfStops() != criteria.numberOfStops()) return false;
        if (criteria.stops() != null && !switch (criteria.stops()) {
            case DIRECT -> item.numberOfStops() == 0;
            case ONE_STOP -> item.numberOfStops() == 1;
            case TWO_OR_MORE -> item.numberOfStops() >= 2;
        }) return false;
        if (criteria.minDurationMinutes() != null && item.totalDurationMinutes() < criteria.minDurationMinutes()) return false;
        if (criteria.maxDurationMinutes() != null && item.totalDurationMinutes() > criteria.maxDurationMinutes()) return false;
        if (criteria.departureTimeRange() != null && !timeMatches(item.departureTime().toLocalTime(), criteria.departureTimeRange())) return false;
        if (criteria.arrivalTimeRange() != null && !timeMatches(item.arrivalTime().toLocalTime(), criteria.arrivalTimeRange())) return false;
        if (criteria.maxLayoverMinutes() != null && item.layovers().stream().anyMatch(l -> l.durationMinutes() > criteria.maxLayoverMinutes())) return false;
        return true;
    }

    private List<ItineraryResponse> sort(List<ItineraryResponse> values, SortBy sortBy) {
        Comparator<ItineraryResponse> comparator = switch (sortBy) {
            case CHEAPEST -> Comparator.comparing(ItineraryResponse::lowestPricePerPassenger);
            case MOST_EXPENSIVE -> Comparator.comparing(ItineraryResponse::lowestPricePerPassenger).reversed();
            case SHORTEST_DURATION -> Comparator.comparingLong(ItineraryResponse::totalDurationMinutes);
            case EARLIEST_ARRIVAL -> Comparator.comparing(ItineraryResponse::arrivalTime);
            case FEWEST_STOPS -> Comparator.comparingInt(ItineraryResponse::numberOfStops);
            case EARLIEST_DEPARTURE -> Comparator.comparing(ItineraryResponse::departureTime);
        };
        return values.stream().sorted(comparator.thenComparing(ItineraryResponse::lowestPricePerPassenger)
                .thenComparingLong(ItineraryResponse::totalDurationMinutes).thenComparingInt(ItineraryResponse::numberOfStops)
                .thenComparing(ItineraryResponse::departureTime).thenComparing(ItineraryResponse::itineraryId)).toList();
    }

    private SearchFacets facets(List<ItineraryResponse> values) {
        return new SearchFacets(values.stream().flatMap(i -> i.segments().stream()).map(s -> s.airline())
                        .distinct().sorted(Comparator.comparing(AirlineSummary::name)).toList(),
                values.stream().map(ItineraryResponse::numberOfStops).distinct().sorted().toList(),
                values.stream().flatMap(i -> i.cabinAvailability().stream()).filter(c -> c.availableSeats() > 0)
                        .map(CabinAvailability::cabinClass).distinct().sorted().toList(),
                values.stream().flatMap(i -> i.fares().stream()).anyMatch(this::baggageIncluded));
    }

    private Recommendations recommendations(List<ItineraryResponse> values) {
        if (values.isEmpty()) return new Recommendations(null, null, null, BEST_VALUE_FORMULA);
        ItineraryResponse cheapest = values.stream().min(Comparator.comparing(ItineraryResponse::lowestPricePerPassenger)
                .thenComparingLong(ItineraryResponse::totalDurationMinutes).thenComparing(ItineraryResponse::itineraryId)).orElseThrow();
        ItineraryResponse shortest = values.stream().min(Comparator.comparingLong(ItineraryResponse::totalDurationMinutes)
                .thenComparing(ItineraryResponse::lowestPricePerPassenger).thenComparing(ItineraryResponse::itineraryId)).orElseThrow();
        BigDecimal minPrice = values.stream().map(ItineraryResponse::lowestPricePerPassenger).min(BigDecimal::compareTo).orElse(BigDecimal.ZERO);
        BigDecimal maxPrice = values.stream().map(ItineraryResponse::lowestPricePerPassenger).max(BigDecimal::compareTo).orElse(BigDecimal.ZERO);
        long minDuration = values.stream().mapToLong(ItineraryResponse::totalDurationMinutes).min().orElse(0);
        long maxDuration = values.stream().mapToLong(ItineraryResponse::totalDurationMinutes).max().orElse(0);
        int maxStops = values.stream().mapToInt(ItineraryResponse::numberOfStops).max().orElse(0);
        ItineraryResponse best = values.stream().min(Comparator.<ItineraryResponse>comparingDouble(i -> score(i, minPrice, maxPrice, minDuration, maxDuration, maxStops))
                .thenComparing(ItineraryResponse::lowestPricePerPassenger).thenComparingLong(ItineraryResponse::totalDurationMinutes)
                .thenComparingInt(ItineraryResponse::numberOfStops).thenComparing(ItineraryResponse::departureTime)
                .thenComparing(ItineraryResponse::itineraryId)).orElseThrow();
        return new Recommendations(cheapest, shortest, best, BEST_VALUE_FORMULA);
    }

    private static double score(ItineraryResponse item, BigDecimal minPrice, BigDecimal maxPrice,
                                long minDuration, long maxDuration, int maxStops) {
        double priceScore = maxPrice.compareTo(minPrice) == 0 ? 0 : item.lowestPricePerPassenger().subtract(minPrice)
                .divide(maxPrice.subtract(minPrice), 8, java.math.RoundingMode.HALF_UP).doubleValue();
        double durationScore = maxDuration == minDuration ? 0 : (double) (item.totalDurationMinutes() - minDuration) / (maxDuration - minDuration);
        double stopScore = maxStops == 0 ? 0 : (double) item.numberOfStops() / maxStops;
        return 0.5 * priceScore + 0.3 * durationScore + 0.2 * stopScore;
    }

    private static <T> PageResponse<T> page(List<T> values, int page, int size) {
        long fromLong = (long) page * size;
        int from = (int) Math.min(fromLong, values.size());
        int to = Math.min(from + size, values.size());
        int pages = values.isEmpty() ? 0 : (int) Math.ceil((double) values.size() / size);
        return new PageResponse<>(values.subList(from, to), page, size, values.size(), pages, page == 0, page + 1 >= pages);
    }

    private static List<CabinAvailability> availableCabins(List<FlightSegment> segments,
            Map<Long, Map<CabinClass, Integer>> seatCounts, Map<Long, Map<CabinClass, Integer>> occupancy) {
        return Arrays.stream(CabinClass.values()).map(cabin -> new CabinAvailability(cabin,
                segments.stream().mapToInt(s -> availableSeats(s, cabin, seatCounts, occupancy)).min().orElse(0)))
                .filter(c -> c.availableSeats() > 0).toList();
    }

    private static int availableSeats(FlightSegment segment, CabinClass cabin,
            Map<Long, Map<CabinClass, Integer>> seatCounts, Map<Long, Map<CabinClass, Integer>> occupancy) {
        Map<CabinClass, Integer> aircraftSeats = seatCounts.getOrDefault(segment.getAircraft().getId(), Map.of());
        Map<CabinClass, Integer> occupiedSeats = occupancy.getOrDefault(segment.getId(), Map.of());
        if (cabin != null) return Math.max(0, aircraftSeats.getOrDefault(cabin, 0) - occupiedSeats.getOrDefault(cabin, 0));
        return Arrays.stream(CabinClass.values()).mapToInt(c -> Math.max(0, aircraftSeats.getOrDefault(c, 0) - occupiedSeats.getOrDefault(c, 0))).sum();
    }

    private static boolean validItinerary(Flight flight) {
        List<FlightSegment> segments = flight.getSegments();
        if (!flight.isItineraryComplete() || segments == null || segments.isEmpty() || flight.getNumberOfStops() == null
                || flight.getNumberOfStops() != segments.size() - 1) return false;
        for (int i = 0; i < segments.size(); i++) {
            FlightSegment current = segments.get(i);
            if (current.getSequenceNumber() == null || current.getSequenceNumber() != i + 1
                    || current.getOriginAirport() == null || current.getDestinationAirport() == null
                    || current.getAirline() == null || current.getAircraft() == null
                    || current.getDepartureTime() == null || current.getArrivalTime() == null
                    || AirportTime.durationMinutes(current.getDepartureTime(), current.getOriginAirport(), current.getArrivalTime(), current.getDestinationAirport()) <= 0
                    || current.getOriginAirport().getId().equals(current.getDestinationAirport().getId())) return false;
            if (i > 0) {
                FlightSegment previous = segments.get(i - 1);
                if (!previous.getDestinationAirport().getId().equals(current.getOriginAirport().getId())) return false;
                long layover = AirportTime.connectionMinutes(previous.getArrivalTime(), previous.getDestinationAirport(), current.getDepartureTime());
                if (layover < 30 || layover > 1440) return false;
            }
        }
        return flight.getOriginAirport() != null && flight.getDestinationAirport() != null
                && flight.getOriginAirport().getId().equals(segments.getFirst().getOriginAirport().getId())
                && flight.getDestinationAirport().getId().equals(segments.getLast().getDestinationAirport().getId())
                && flight.getDepartureTime() != null && flight.getDepartureTime().equals(segments.getFirst().getDepartureTime())
                && flight.getArrivalTime() != null && flight.getArrivalTime().equals(segments.getLast().getArrivalTime());
    }

    private static List<SegmentResponse> segmentResponses(List<FlightSegment> segments,
                                                           Map<Long, List<ServiceDtos.Response>> servicesByAirline) {
        return segments.stream().map(s -> new SegmentResponse(s.getId(), s.getSequenceNumber(), airline(s.getAirline()),
                s.getAircraft().getId(), s.getAircraft().getModel(), s.getFlightNumber(), airport(s.getOriginAirport()),
                airport(s.getDestinationAirport()), s.getDepartureTime(), s.getArrivalTime(),
                AirportTime.durationMinutes(s.getDepartureTime(), s.getOriginAirport(), s.getArrivalTime(), s.getDestinationAirport()),
                servicesByAirline.getOrDefault(s.getAirline().getId(), List.of()))).toList();
    }

    private static List<ServiceDtos.Response> resolveServices(Long airlineId,
            List<com.flightplatform.backend.entity.Service> globalServices,
            List<com.flightplatform.backend.entity.Service> ownedServices,
            List<com.flightplatform.backend.entity.Service> linkedServices,
            Set<String> paidAddonNames) {
        Map<Long, ServiceDtos.Response> byId = new LinkedHashMap<>();
        java.util.stream.Stream.concat(globalServices.stream(), ownedServices.stream())
                .filter(service -> !paidAddonNames.contains(service.getName().trim().toLowerCase(Locale.ROOT)))
                .forEach(service -> byId.put(service.getId(), new ServiceDtos.Response(service.getId(), service.getName(), service.getDescription())));
        linkedServices.stream().filter(service -> service.getAirline() == null
                        || airlineId.equals(service.getAirline().getId()))
                .filter(service -> !paidAddonNames.contains(service.getName().trim().toLowerCase(Locale.ROOT)))
                .forEach(service -> byId.putIfAbsent(service.getId(), new ServiceDtos.Response(service.getId(), service.getName(), service.getDescription())));
        return List.copyOf(byId.values());
    }

    private static List<LayoverResponse> layovers(List<FlightSegment> segments) {
        List<LayoverResponse> values = new ArrayList<>();
        for (int i = 0; i < segments.size() - 1; i++) {
            FlightSegment current = segments.get(i), next = segments.get(i + 1);
            values.add(new LayoverResponse(airport(current.getDestinationAirport()), current.getArrivalTime(), next.getDepartureTime(),
                    AirportTime.connectionMinutes(current.getArrivalTime(), current.getDestinationAirport(), next.getDepartureTime())));
        }
        return values;
    }

    private static FareOption fareOption(FlightFare fare, int passengers, List<ServiceDtos.Response> services) {
        BigDecimal total = fare.getPrice().multiply(BigDecimal.valueOf(passengers));
        return new FareOption(fare.getId(), "Base ticket", fare.getPrice(), total, fare.getCurrency(), null,
                fare.getPersonalItemIncluded(), fare.getCabinBagIncluded(), fare.getCheckedBagsIncluded(),
                fare.getCheckedBagWeightKg(), fare.getChangesAllowed(), fare.getRefundAllowed(), services,
                fare.getPersonalItemLengthCm(), fare.getPersonalItemWidthCm(), fare.getPersonalItemHeightCm());
    }

    private boolean validFare(FlightFare fare) { return fare.getPrice() != null && fare.getPrice().signum() >= 0 && fare.getCurrency() != null; }
    private boolean baggageIncluded(FareOption fare) { return Boolean.TRUE.equals(fare.cabinBagIncluded()) || (fare.checkedBagsIncluded() != null && fare.checkedBagsIncluded() > 0); }
    private static AirlineSummary airline(Airline airline) { return new AirlineSummary(airline.getId(), airline.getName(), airline.getCode()); }
    private static AirportSummary airport(Airport airport) { return new AirportSummary(airport.getId(), airport.getName(), airport.getIataCode(), airport.getCity(), airport.getCountry()); }

    private static boolean timeMatches(LocalTime time, TimeRange range) {
        return switch (range) {
            case NIGHT -> time.isBefore(LocalTime.of(6, 0));
            case MORNING -> !time.isBefore(LocalTime.of(6, 0)) && time.isBefore(LocalTime.NOON);
            case AFTERNOON -> !time.isBefore(LocalTime.NOON) && time.isBefore(LocalTime.of(18, 0));
            case EVENING -> !time.isBefore(LocalTime.of(18, 0));
        };
    }

    private static void validate(Criteria c) {
        if (c == null || c.origin() == null || !c.origin().trim().matches("(?i)[a-z]{3}")
                || c.destination() == null || !c.destination().trim().matches("(?i)[a-z]{3}")
                || c.departureDate() == null) throw new BusinessRuleException("Valid origin, destination and departure date are required");
        if (c.origin().equalsIgnoreCase(c.destination())) throw new BusinessRuleException("Origin and destination must differ");
        if (c.departureDate().isBefore(LocalDate.now())) throw new BusinessRuleException("Departure date cannot be in the past");
        if (c.returnDate() != null && c.returnDate().isBefore(c.departureDate())) throw new BusinessRuleException("Return date must be on or after departure date");
        validatePassengerCount(c.passengers() == null ? 1 : c.passengers());
        if (c.page() == null || c.page() < 0 || c.size() == null || c.size() < 1 || c.size() > 100) throw new BusinessRuleException("Page must be non-negative and page size must be between 1 and 100");
        if (c.minPrice() != null && c.minPrice().signum() < 0 || c.maxPrice() != null && c.maxPrice().signum() < 0
                || c.minPrice() != null && c.maxPrice() != null && c.minPrice().compareTo(c.maxPrice()) > 0) throw new BusinessRuleException("Fare price range is invalid");
        if (c.minDurationMinutes() != null && c.minDurationMinutes() < 0 || c.maxDurationMinutes() != null && c.maxDurationMinutes() < 0
                || c.minDurationMinutes() != null && c.maxDurationMinutes() != null && c.minDurationMinutes() > c.maxDurationMinutes()) throw new BusinessRuleException("Travel duration range is invalid");
        if (c.numberOfStops() != null && c.numberOfStops() < 0 || c.maxLayoverMinutes() != null && c.maxLayoverMinutes() < 0) throw new BusinessRuleException("Stops and layover limits cannot be negative");
        if (c.sortBy() == null) throw new BusinessRuleException("Sort option is required");
    }

    private static void validatePassengerCount(int passengers) {
        if (passengers < 1 || passengers > 9) throw new BusinessRuleException("Passenger count must be between 1 and 9");
    }

    private static void validateRouteAndPassengers(String origin, String destination, int passengers) {
        if (origin == null || !origin.trim().matches("(?i)[a-z]{3}") || destination == null
                || !destination.trim().matches("(?i)[a-z]{3}")) throw new BusinessRuleException("Valid origin and destination IATA codes are required");
        if (origin.trim().equalsIgnoreCase(destination.trim())) throw new BusinessRuleException("Origin and destination must differ");
        validatePassengerCount(passengers);
    }
}
