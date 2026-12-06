package com.flightplatform.backend.service;

import com.flightplatform.backend.dto.PageResponse;
import com.flightplatform.backend.dto.ScheduleDtos;
import com.flightplatform.backend.entity.*;
import com.flightplatform.backend.exception.BusinessRuleException;
import com.flightplatform.backend.exception.InvalidOperationException;
import com.flightplatform.backend.exception.ResourceNotFoundException;
import com.flightplatform.backend.repository.*;
import com.flightplatform.backend.security.AuthorizationService;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.*;
import java.util.stream.Collectors;

/**
 * M-3 (D12): the airline admin creates, edits, activates and deactivates its recurring schedules.
 *
 * <p>Changes reach the generated flights through {@link FlightScheduleGenerationService#synchronize}: a change of
 * time, aircraft or price updates the future flights in place; a change of recurrence or validity deletes the dates
 * that no longer occur and generates the new ones. Flights with bookings, flights edited by hand and past flights
 * are never touched. The impact shown before saving is computed by the same code, without writing.</p>
 */
@org.springframework.stereotype.Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class FlightScheduleService {
    static final int MIN_LEG_MINUTES = 20;
    static final int MAX_LEG_MINUTES = FlightService.MAX_SEGMENT_MINUTES;
    static final int MIN_LAYOVER_MINUTES = 30;
    static final int MAX_LAYOVER_MINUTES = 1440;
    static final int MAX_INTERVAL_DAYS = 30;
    private static final BigDecimal MAX_VARIATION = new BigDecimal("50");

    private final FlightScheduleRepository scheduleRepository;
    private final FlightScheduleGenerationService generator;
    private final FlightRepository flightRepository;
    private final AircraftRepository aircraftRepository;
    private final AircraftSeatRepository aircraftSeatRepository;
    private final AirportRepository airportRepository;
    private final AirlineRepository airlineRepository;
    private final UserRepository userRepository;
    private final AuthorizationService authorizationService;

    // ------------------------------------------------------------------ reads

    public PageResponse<ScheduleDtos.Response> list(Boolean active, String search, int page, int size) {
        if (page < 0 || size < 1 || size > 100) throw new BusinessRuleException("Page must be 0 or more and size between 1 and 100");
        Long airlineId = authorizationService.currentAirlineId();
        String pattern = search == null || search.isBlank() ? null : "%" + search.trim().toLowerCase(Locale.ROOT) + "%";
        Page<FlightSchedule> schedules = scheduleRepository.searchForAirline(airlineId, active, pattern,
                PageRequest.of(page, size, Sort.by(Sort.Order.desc("active"), Sort.Order.asc("flightNumber"), Sort.Order.asc("id"))));
        List<Long> ids = schedules.getContent().stream().map(FlightSchedule::getId).toList();
        Map<Long, Long> upcoming = new HashMap<>(), booked = new HashMap<>();
        if (!ids.isEmpty()) {
            LocalDate from = LocalDate.now(java.time.ZoneOffset.UTC).minusDays(1);
            flightRepository.countUpcomingBySchedule(ids, from).forEach(row -> upcoming.put((Long) row[0], (Long) row[1]));
            flightRepository.countBookedUpcomingBySchedule(ids, from).forEach(row -> booked.put((Long) row[0], (Long) row[1]));
        }
        return PageResponse.from(schedules, s -> toResponse(s, upcoming.getOrDefault(s.getId(), 0L), booked.getOrDefault(s.getId(), 0L)));
    }

    public ScheduleDtos.Detail detail(Long id) {
        return toDetail(own(id));
    }

    // ------------------------------------------------------------------ writes

    @Transactional
    public ScheduleDtos.Result create(ScheduleDtos.Request request) {
        Long airlineId = authorizationService.currentAirlineId();
        FlightSchedule schedule = new FlightSchedule();
        schedule.setAirline(airlineRepository.getReferenceById(airlineId));
        apply(request, schedule, true, airlineId);
        requireUniqueNumbers(schedule, airlineId);
        schedule.setActive(true);
        schedule.setScheduleKey("ADM-" + airlineId + "-" + UUID.randomUUID().toString().replace("-", "").substring(0, 16).toUpperCase(Locale.ROOT));
        schedule.setCreatedBy(userRepository.getReferenceById(authorizationService.currentUserId()));
        schedule = scheduleRepository.saveAndFlush(schedule);
        FlightScheduleGenerationService.Impact impact = generator.synchronize(schedule, FlightScheduleGenerationService.Change.ALL);
        return new ScheduleDtos.Result(toDetail(schedule), toDto(impact));
    }

    @Transactional
    public ScheduleDtos.Result update(Long id, ScheduleDtos.Request request) {
        Long airlineId = authorizationService.currentAirlineId();
        FlightSchedule schedule = ownForUpdate(id, airlineId);
        if (request.version() == null || request.version() != schedule.getVersion()) {
            throw new InvalidOperationException("This schedule was changed by someone else; reload it and try again");
        }
        requireEditable(schedule);
        FlightScheduleGenerationService.Change change = apply(request, schedule, false, airlineId);
        if (schedule.isActive()) requireUniqueNumbers(schedule, airlineId);
        schedule = scheduleRepository.saveAndFlush(schedule);
        FlightScheduleGenerationService.Impact impact = schedule.isActive()
                ? generator.synchronize(schedule, change) : new FlightScheduleGenerationService.Impact(0, 0, 0, 0, 0, List.of());
        return new ScheduleDtos.Result(toDetail(schedule), toDto(impact));
    }

    /** Deletes the future flights without bookings; booked flights stay and keep flying. */
    @Transactional
    public ScheduleDtos.Result deactivate(Long id) {
        Long airlineId = authorizationService.currentAirlineId();
        FlightSchedule schedule = ownForUpdate(id, airlineId);
        if (!schedule.isActive()) throw new BusinessRuleException("This schedule is already inactive");
        schedule.setActive(false);
        schedule = scheduleRepository.saveAndFlush(schedule);
        FlightScheduleGenerationService.Impact impact = generator.synchronize(schedule, FlightScheduleGenerationService.Change.NONE);
        return new ScheduleDtos.Result(toDetail(schedule), toDto(impact));
    }

    @Transactional
    public ScheduleDtos.Result activate(Long id) {
        Long airlineId = authorizationService.currentAirlineId();
        FlightSchedule schedule = ownForUpdate(id, airlineId);
        if (schedule.isActive()) throw new BusinessRuleException("This schedule is already active");
        requireEditable(schedule);
        requireActivatable(schedule);
        requireUniqueNumbers(schedule, airlineId);
        schedule.setActive(true);
        schedule = scheduleRepository.saveAndFlush(schedule);
        FlightScheduleGenerationService.Impact impact = generator.synchronize(schedule, FlightScheduleGenerationService.Change.NONE);
        return new ScheduleDtos.Result(toDetail(schedule), toDto(impact));
    }

    /** What saving, activating or deactivating would do; computed by the same rules, nothing is written. */
    public ScheduleDtos.Impact preview(ScheduleDtos.PreviewRequest request) {
        Long airlineId = authorizationService.currentAirlineId();
        if (request.scheduleId() == null) {
            if (request.action() != ScheduleDtos.Action.SAVE || request.schedule() == null) {
                throw new BusinessRuleException("A new schedule can only be previewed with its settings");
            }
            FlightSchedule draft = new FlightSchedule();
            draft.setAirline(airlineRepository.getReferenceById(airlineId));
            apply(request.schedule(), draft, true, airlineId);
            draft.setActive(true);
            draft.setScheduleKey("PREVIEW");
            requireUniqueNumbers(draft, airlineId);
            return toDto(generator.preview(draft, null, FlightScheduleGenerationService.Change.ALL));
        }
        FlightSchedule existing = own(request.scheduleId());
        FlightSchedule draft = copyOf(existing);
        FlightScheduleGenerationService.Change change = FlightScheduleGenerationService.Change.NONE;
        switch (request.action()) {
            case SAVE -> {
                if (request.schedule() == null) throw new BusinessRuleException("The schedule settings are required");
                requireEditable(existing);
                change = apply(request.schedule(), draft, false, airlineId);
                if (!draft.isActive()) return toDto(new FlightScheduleGenerationService.Impact(0, 0, 0, 0, 0, List.of()));
                requireUniqueNumbers(draft, airlineId);
            }
            case ACTIVATE -> {
                if (existing.isActive()) throw new BusinessRuleException("This schedule is already active");
                requireEditable(existing);
                requireActivatable(existing);
                requireUniqueNumbers(existing, airlineId);
                draft.setActive(true);
            }
            case DEACTIVATE -> {
                if (!existing.isActive()) throw new BusinessRuleException("This schedule is already inactive");
                draft.setActive(false);
            }
        }
        return toDto(generator.preview(draft, existing.getId(), change));
    }

    // ------------------------------------------------------------------ rules

    /**
     * Validates the request and copies it into {@code schedule}; returns which parts changed (for an update).
     * Route and flight numbers are fixed after creation, so generated flights keep their legs and numbers.
     */
    private FlightScheduleGenerationService.Change apply(ScheduleDtos.Request r, FlightSchedule s, boolean creating, Long airlineId) {
        Aircraft aircraft = ownAircraft(r.aircraftId(), airlineId);
        Airport origin = airport(r.originAirportId()), destination = airport(r.destinationAirportId());
        Airport connection = r.connectionAirportId() == null ? null : airport(r.connectionAirportId());
        String number = normalizeNumber(r.flightNumber(), "Flight number");
        String connectionNumber = connection == null ? null : normalizeNumber(r.connectionFlightNumber(), "Connecting flight number");

        if (origin.getId().equals(destination.getId())) throw new BusinessRuleException("Origin and destination must be different airports");
        if (connection != null && (connection.getId().equals(origin.getId()) || connection.getId().equals(destination.getId()))) {
            throw new BusinessRuleException("The connection airport must differ from the origin and the destination");
        }
        if (!creating && (!Objects.equals(s.getOriginAirport().getId(), origin.getId())
                || !Objects.equals(s.getDestinationAirport().getId(), destination.getId())
                || !Objects.equals(s.getConnectionAirport() == null ? null : s.getConnectionAirport().getId(), connection == null ? null : connection.getId())
                || !Objects.equals(s.getFlightNumber(), number) || !Objects.equals(s.getConnectionFlightNumber(), connectionNumber))) {
            throw new BusinessRuleException("The route and flight numbers of a schedule cannot change; deactivate it and create a new schedule");
        }
        requireLeg(r.firstLegDurationMinutes(), "First leg duration");
        Aircraft connectionAircraft = null;
        int layover = 0, secondLeg = 0;
        if (connection != null) {
            if (r.connectionAircraftId() == null) throw new BusinessRuleException("The connecting leg needs an aircraft of your airline");
            connectionAircraft = ownAircraft(r.connectionAircraftId(), airlineId);
            if (number.equals(connectionNumber)) throw new BusinessRuleException("The two legs need different flight numbers");
            if (r.layoverMinutes() == null || r.layoverMinutes() < MIN_LAYOVER_MINUTES || r.layoverMinutes() > MAX_LAYOVER_MINUTES) {
                throw new BusinessRuleException("Layover must be between 30 minutes and 24 hours");
            }
            requireLeg(r.secondLegDurationMinutes(), "Second leg duration");
            layover = r.layoverMinutes();
            secondLeg = r.secondLegDurationMinutes();
        } else if (r.connectionAircraftId() != null || (r.connectionFlightNumber() != null && !r.connectionFlightNumber().isBlank())
                || (r.layoverMinutes() != null && r.layoverMinutes() != 0) || (r.secondLegDurationMinutes() != null && r.secondLegDurationMinutes() != 0)) {
            throw new BusinessRuleException("Connecting leg details need a connection airport");
        }

        Set<java.time.DayOfWeek> days = r.operatingDays() == null ? Set.of() : r.operatingDays();
        Integer interval = null;
        switch (r.recurrenceType()) {
            case DAILY -> days = Set.of();
            case WEEKLY -> { if (days.isEmpty()) throw new BusinessRuleException("A weekly schedule needs at least one operating day"); }
            case INTERVAL -> {
                if (r.recurrenceIntervalDays() == null || r.recurrenceIntervalDays() < 1 || r.recurrenceIntervalDays() > MAX_INTERVAL_DAYS) {
                    throw new BusinessRuleException("The interval must be between 1 and 30 days");
                }
                interval = r.recurrenceIntervalDays();
                days = Set.of();
            }
        }

        LocalDate today = LocalDate.now(AirportTime.zone(origin));
        boolean startChanged = creating || !r.effectiveStartDate().equals(s.getEffectiveStartDate());
        if (startChanged && r.effectiveStartDate().isBefore(today)) throw new BusinessRuleException("The schedule cannot start in the past");
        if (r.effectiveEndDate().isBefore(r.effectiveStartDate())) throw new BusinessRuleException("The end date cannot be before the start date");
        LocalDate validityFrom = r.effectiveStartDate().isAfter(today) ? r.effectiveStartDate() : today;
        if (r.effectiveEndDate().isAfter(validityFrom.plusYears(1))) throw new BusinessRuleException("A schedule can be valid for at most one year");
        if (r.currency() != null && !"EUR".equalsIgnoreCase(r.currency().trim())) throw new BusinessRuleException("Schedules are priced in EUR");
        if (r.priceVariationPercent().signum() < 0 || r.priceVariationPercent().compareTo(MAX_VARIATION) > 0) {
            throw new BusinessRuleException("Price variation must be between 0 and 50 percent");
        }

        FlightScheduleGenerationService.Change change = creating ? FlightScheduleGenerationService.Change.ALL
                : new FlightScheduleGenerationService.Change(
                !Objects.equals(s.getDepartureTime(), r.departureTime()) || s.getFirstLegDurationMinutes() != r.firstLegDurationMinutes()
                        || s.getLayoverMinutes() != layover || s.getSecondLegDurationMinutes() != secondLeg,
                !Objects.equals(s.getAircraft().getId(), aircraft.getId())
                        || !Objects.equals(s.getConnectionAircraft() == null ? null : s.getConnectionAircraft().getId(),
                        connectionAircraft == null ? null : connectionAircraft.getId()),
                s.getBaseFarePrice().compareTo(r.baseFarePrice()) != 0 || s.getPriceVariationPercent().compareTo(r.priceVariationPercent()) != 0
                        || s.isRefundAllowed() != r.refundAllowed());

        s.setAircraft(aircraft);
        s.setOriginAirport(origin);
        s.setDestinationAirport(destination);
        s.setConnectionAirport(connection);
        s.setConnectionAirline(connection == null ? null : aircraft.getAirline());
        s.setConnectionAircraft(connectionAircraft);
        s.setFlightNumber(number);
        s.setConnectionFlightNumber(connectionNumber);
        s.setDepartureTime(r.departureTime().withSecond(0).withNano(0));
        s.setFirstLegDurationMinutes(r.firstLegDurationMinutes());
        s.setLayoverMinutes(layover);
        s.setSecondLegDurationMinutes(secondLeg);
        s.setRecurrenceType(r.recurrenceType());
        s.setRecurrenceIntervalDays(interval);
        if (!s.getOperatingDays().equals(days)) { // in place: replacing the collection would bump the version twice
            s.getOperatingDays().clear();
            s.getOperatingDays().addAll(days);
        }
        s.setEffectiveStartDate(r.effectiveStartDate());
        s.setEffectiveEndDate(r.effectiveEndDate());
        s.setBaseFarePrice(r.baseFarePrice().setScale(2, java.math.RoundingMode.HALF_UP));
        s.setCurrency("EUR");
        s.setPriceVariationPercent(r.priceVariationPercent().setScale(2, java.math.RoundingMode.HALF_UP));
        s.setRefundAllowed(r.refundAllowed());
        return change;
    }

    /** A flight number is used by at most one active schedule of the airline at a time. */
    private void requireUniqueNumbers(FlightSchedule s, Long airlineId) {
        Set<String> numbers = new HashSet<>();
        numbers.add(s.getFlightNumber());
        if (s.getConnectionFlightNumber() != null) numbers.add(s.getConnectionFlightNumber());
        for (FlightSchedule other : scheduleRepository.findByAirline_IdAndActiveTrue(airlineId)) {
            if (other.getId().equals(s.getId())) continue; // s.getId() is null for a new schedule
            boolean sameNumber = numbers.contains(other.getFlightNumber())
                    || (other.getConnectionFlightNumber() != null && numbers.contains(other.getConnectionFlightNumber()));
            if (sameNumber && overlaps(s, other)) {
                throw new BusinessRuleException("Flight number " + (numbers.contains(other.getFlightNumber()) ? other.getFlightNumber()
                        : other.getConnectionFlightNumber()) + " is already used by another active schedule in the same period");
            }
        }
    }

    private static boolean overlaps(FlightSchedule a, FlightSchedule b) {
        LocalDate aEnd = a.getEffectiveEndDate() == null ? LocalDate.MAX : a.getEffectiveEndDate();
        LocalDate bEnd = b.getEffectiveEndDate() == null ? LocalDate.MAX : b.getEffectiveEndDate();
        return !a.getEffectiveStartDate().isAfter(bEnd) && !b.getEffectiveStartDate().isAfter(aEnd);
    }

    /** Seeded schedules whose connecting leg is operated by another airline can only be deactivated. */
    private static void requireEditable(FlightSchedule s) {
        String reason = readOnlyReason(s);
        if (reason != null) throw new BusinessRuleException(reason);
    }

    private static String readOnlyReason(FlightSchedule s) {
        if (s.getConnectionAirline() != null && !s.getConnectionAirline().getId().equals(s.getAirline().getId())) {
            return "The connecting leg of this schedule is operated by another airline; it can only be deactivated";
        }
        return null;
    }

    private void requireActivatable(FlightSchedule s) {
        LocalDate today = LocalDate.now(AirportTime.zone(s.getOriginAirport()));
        if (s.getEffectiveEndDate() != null && s.getEffectiveEndDate().isBefore(today)) {
            throw new BusinessRuleException("This schedule has ended; change its dates before activating it");
        }
        if (aircraftSeatRepository.countByAircraft_Id(s.getAircraft().getId()) == 0
                || (s.getConnectionAircraft() != null && aircraftSeatRepository.countByAircraft_Id(s.getConnectionAircraft().getId()) == 0)) {
            throw new BusinessRuleException("Configure the seats of the aircraft before activating this schedule");
        }
        if (!FlightScheduleGenerationService.isValid(s)) throw new BusinessRuleException("This schedule is incomplete; edit it before activating it");
    }

    private static void requireLeg(Integer minutes, String label) {
        if (minutes == null || minutes < MIN_LEG_MINUTES || minutes > MAX_LEG_MINUTES) {
            throw new BusinessRuleException(label + " must be between 20 minutes and 20 hours");
        }
    }

    private static String normalizeNumber(String value, String label) {
        if (value == null || value.isBlank()) throw new BusinessRuleException(label + " is required");
        String number = value.trim().toUpperCase(Locale.ROOT);
        if (!FlightService.FLIGHT_NUMBER.matcher(number).matches()) {
            throw new BusinessRuleException(label + " must look like RO123 or W62345 (airline code and 1-4 digits)");
        }
        return number;
    }

    private Aircraft ownAircraft(Long id, Long airlineId) {
        Aircraft aircraft = aircraftRepository.findById(id).orElseThrow(() -> new ResourceNotFoundException("Aircraft", id));
        if (!aircraft.getAirline().getId().equals(airlineId)) throw new ResourceNotFoundException("Aircraft", id);
        if (aircraftSeatRepository.countByAircraft_Id(id) == 0) {
            throw new BusinessRuleException("Aircraft " + aircraft.getRegistrationNumber() + " has no seats configured");
        }
        return aircraft;
    }

    private Airport airport(Long id) {
        return airportRepository.findById(id).orElseThrow(() -> new ResourceNotFoundException("Airport", id));
    }

    private FlightSchedule own(Long id) {
        Long airlineId = authorizationService.currentAirlineId();
        return scheduleRepository.findByIdAndAirline_Id(id, airlineId).orElseThrow(() -> new ResourceNotFoundException("Schedule", id));
    }

    private FlightSchedule ownForUpdate(Long id, Long airlineId) {
        FlightSchedule schedule = scheduleRepository.findByIdForUpdate(id)
                .filter(s -> s.getAirline().getId().equals(airlineId))
                .orElseThrow(() -> new ResourceNotFoundException("Schedule", id));
        entityManager.refresh(schedule); // locked now: read the latest committed state (another admin may have saved)
        return schedule;
    }

    @jakarta.persistence.PersistenceContext
    private jakarta.persistence.EntityManager entityManager;

    private static FlightSchedule copyOf(FlightSchedule s) {
        FlightSchedule c = new FlightSchedule(); // transient: never persisted
        c.setId(s.getId());
        c.setAirline(s.getAirline()); c.setAircraft(s.getAircraft());
        c.setOriginAirport(s.getOriginAirport()); c.setDestinationAirport(s.getDestinationAirport());
        c.setConnectionAirport(s.getConnectionAirport()); c.setConnectionAirline(s.getConnectionAirline());
        c.setConnectionAircraft(s.getConnectionAircraft());
        c.setFlightNumber(s.getFlightNumber()); c.setConnectionFlightNumber(s.getConnectionFlightNumber());
        c.setDepartureTime(s.getDepartureTime()); c.setFirstLegDurationMinutes(s.getFirstLegDurationMinutes());
        c.setLayoverMinutes(s.getLayoverMinutes()); c.setSecondLegDurationMinutes(s.getSecondLegDurationMinutes());
        c.setRecurrenceType(s.getRecurrenceType()); c.setRecurrenceIntervalDays(s.getRecurrenceIntervalDays());
        c.setOperatingDays(new HashSet<>(s.getOperatingDays()));
        c.setEffectiveStartDate(s.getEffectiveStartDate()); c.setEffectiveEndDate(s.getEffectiveEndDate());
        c.setActive(s.isActive()); c.setBaseFarePrice(s.getBaseFarePrice()); c.setCurrency(s.getCurrency());
        c.setPriceVariationPercent(s.getPriceVariationPercent()); c.setRefundAllowed(s.isRefundAllowed());
        c.setScheduleKey(s.getScheduleKey());
        return c;
    }

    // ------------------------------------------------------------------ mapping

    private ScheduleDtos.Detail toDetail(FlightSchedule s) {
        LocalDate from = LocalDate.now(java.time.ZoneOffset.UTC).minusDays(1);
        long upcoming = flightRepository.countUpcomingBySchedule(List.of(s.getId()), from).stream().mapToLong(row -> (Long) row[1]).sum();
        long booked = flightRepository.countBookedUpcomingBySchedule(List.of(s.getId()), from).stream().mapToLong(row -> (Long) row[1]).sum();
        return new ScheduleDtos.Detail(toResponse(s, upcoming, booked), generator.nextDates(s, 10));
    }

    private static ScheduleDtos.Response toResponse(FlightSchedule s, long upcoming, long booked) {
        String reason = readOnlyReason(s);
        return new ScheduleDtos.Response(s.getId(), s.getFlightNumber(), s.getConnectionFlightNumber(),
                aircraft(s.getAircraft()), aircraft(s.getConnectionAircraft()),
                airport(s.getOriginAirport()), airport(s.getConnectionAirport()), airport(s.getDestinationAirport()),
                s.getDepartureTime(), s.getFirstLegDurationMinutes(), s.getLayoverMinutes(), s.getSecondLegDurationMinutes(),
                s.totalDurationMinutes(), s.getRecurrenceType(),
                s.getOperatingDays().stream().sorted().toList(), s.getRecurrenceIntervalDays(),
                s.getEffectiveStartDate(), s.getEffectiveEndDate(), s.isActive(),
                s.getBaseFarePrice(), s.getCurrency(), s.getPriceVariationPercent(), s.isRefundAllowed(), s.getVersion(),
                s.getCreatedBy() == null ? null : (s.getCreatedBy().getFirstName() + " " + s.getCreatedBy().getLastName()).trim(),
                s.getUpdatedAt(), upcoming, booked, reason == null, reason);
    }

    private static ScheduleDtos.AircraftRef aircraft(Aircraft a) {
        return a == null ? null : new ScheduleDtos.AircraftRef(a.getId(), a.getModel(), a.getRegistrationNumber());
    }

    private static ScheduleDtos.AirportRef airport(Airport a) {
        return a == null ? null : new ScheduleDtos.AirportRef(a.getId(), a.getIataCode(), a.getCity(), a.getTimezone());
    }

    private static ScheduleDtos.Impact toDto(FlightScheduleGenerationService.Impact i) {
        return new ScheduleDtos.Impact(i.created(), i.updated(), i.removed(), i.kept(), i.unchanged(), i.nextDates());
    }
}
