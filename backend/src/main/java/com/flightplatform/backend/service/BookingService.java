package com.flightplatform.backend.service;

import com.flightplatform.backend.entity.*;
import com.flightplatform.backend.dto.BookingDtos;
import com.flightplatform.backend.dto.PassengerDtos;
import com.flightplatform.backend.exception.BusinessRuleException;
import com.flightplatform.backend.exception.InvalidOperationException;
import com.flightplatform.backend.exception.ResourceNotFoundException;
import com.flightplatform.backend.repository.*;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.Objects;
import java.util.Set;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class BookingService {
    private final BookingRepository bookingRepository;
    private final UserRepository userRepository;
    private final FlightFareRepository fareRepository;
    private final BookingFlightRepository bookingFlightRepository;
    private final BookingSeatRepository bookingSeatRepository;
    private final BookingAddonRepository bookingAddonRepository;
    private final PaymentRepository paymentRepository;
    private final FlightRepository flightRepository;
    private final FlightSegmentRepository flightSegmentRepository;
    private final AircraftSeatRepository aircraftSeatRepository;
    private final PassengerRepository passengerRepository;
    private final AddonRepository addonRepository;
    private final SeatCapacityService seatCapacityService;
    @org.springframework.beans.factory.annotation.Autowired
    private FlightAddonPriceRepository flightAddonPriceRepository;
    /** Check-in phase 2: CHECKED_IN blocks the refund; cancellations end or void the check-in data (null in mock tests). */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.flightplatform.backend.service.checkin.CheckinLifecycle checkinLifecycle;
    /** Check-in phase 3: check-in summary per direction on the booking list and details (null in mock tests). */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.flightplatform.backend.service.checkin.CheckinSummaryService checkinSummaryService;
    private static final int RESERVATION_MINUTES = 15;
    /** Maximum passengers on one booking, enforced both at creation and when passengers are added later. */
    public static final int MAX_PASSENGERS = 9;
    private static final long MIN_RETURN_GAP_MINUTES = 30;

    /** D8: refundable confirmed bookings can be cancelled until this many hours before the first departure. */
    @org.springframework.beans.factory.annotation.Value("${booking.cancellation.deadline-hours:24}")
    private long cancellationDeadlineHours = 24;

    /** Why a booking can or cannot be cancelled by its customer right now. */
    public record CancellationEligibility(boolean cancellable, String blockedReason) {
        static CancellationEligibility allowed() { return new CancellationEligibility(true, null); }
        static CancellationEligibility blocked(String reason) { return new CancellationEligibility(false, reason); }
    }
    public static final String NON_REFUNDABLE_FARE = "NON_REFUNDABLE_FARE";
    public static final String DEADLINE_PASSED = "DEADLINE_PASSED";
    public static final String NOT_PAID = "NOT_PAID";
    public static final String NOT_ACTIVE = "NOT_ACTIVE";
    /** Check-in phase 2 (§6): a completed online check-in ends the right to cancel with a refund. */
    public static final String CHECKED_IN = "CHECKED_IN";

    public Booking getById(Long id) { return bookingRepository.findById(id).orElseThrow(() -> new ResourceNotFoundException("Booking", id)); }
    public List<BookingFlight> getFlightSegments(Long bookingId) {
        if (!bookingRepository.existsById(bookingId)) throw new ResourceNotFoundException("Booking", bookingId);
        List<BookingFlight> segments = bookingFlightRepository.findByBooking_Id(bookingId);
        segments.forEach(segment -> {
            Flight flight = segment.getFlight();
            flight.getFlightNumber();
            flight.getOriginAirport().getIataCode();
            flight.getDestinationAirport().getIataCode();
            flight.getSegments().forEach(flightSegment -> {
                flightSegment.getFlightNumber();
                flightSegment.getAirline().getName();
                flightSegment.getAircraft().getModel();
                flightSegment.getOriginAirport().getIataCode();
                flightSegment.getDestinationAirport().getIataCode();
            });
            segment.getFare().getFareName();
            segment.getSeats().forEach(seat -> {
                seat.getPassenger().getFirstName();
                seat.getAircraftSeat().getSeatNumber();
            });
            segment.getAddons().forEach(addon -> addon.getAddon().getName());
        });
        return segments;
    }
    public Booking getByReference(String reference) {
        String code = AirlineService.requireText(reference, "Booking reference");
        return bookingRepository.findByBookingReference(code).orElseThrow(() -> new ResourceNotFoundException("Booking not found with reference: " + code));
    }
    public List<Booking> getHistoryForUser(Long userId) {
        if (!userRepository.existsById(userId)) throw new ResourceNotFoundException("User", userId);
        return bookingRepository.findByUser_Id(userId);
    }
    public List<Payment> getPayments(Long bookingId) {
        if (!bookingRepository.existsById(bookingId)) throw new ResourceNotFoundException("Booking", bookingId);
        return paymentRepository.findByBooking_Id(bookingId);
    }
    public Booking getForUser(Long bookingId, Long userId) {
        Booking booking = getById(bookingId);
        if (!booking.getUser().getId().equals(userId)) throw new InvalidOperationException("Booking does not belong to the requested user");
        return booking;
    }

    /**
     * Creates a pending booking and holds the selected seats atomically. Seats are optional (check-in phase 1): a
     * passenger without a seat still uses one place in the cabin of the direction, so the cabin capacity is checked
     * per passenger under the flight locks.
     */
    @Transactional
    public Booking createBooking(Long userId, BookingDtos.CreateRequest request) {
        if (request == null || request.passengers() == null || request.passengers().isEmpty()
                || request.passengers().size() > MAX_PASSENGERS || request.itineraries() == null
                || request.itineraries().isEmpty() || request.itineraries().size() > 2) {
            throw new BusinessRuleException("A booking requires one to nine passengers and one or two itineraries");
        }
        User user = userRepository.findById(userId).orElseThrow(() -> new ResourceNotFoundException("User", userId));
        List<BookingDtos.ItinerarySelection> selections = request.itineraries();
        List<Long> flightIds = selections.stream().map(BookingDtos.ItinerarySelection::flightId).toList();
        List<Long> fareIds = selections.stream().map(BookingDtos.ItinerarySelection::fareId).toList();
        if (flightIds.stream().anyMatch(Objects::isNull) || flightIds.size() != new HashSet<>(flightIds).size()) {
            throw new BusinessRuleException("Each itinerary must be selected only once");
        }
        if (fareIds.stream().anyMatch(Objects::isNull) || fareIds.size() != new HashSet<>(fareIds).size()) {
            throw new BusinessRuleException("Each fare must be selected only once");
        }

        Map<Long, FlightFare> fares = fareRepository.findAllById(fareIds).stream()
                .collect(Collectors.toMap(FlightFare::getId, Function.identity()));
        if (fares.size() != fareIds.size()) throw new ResourceNotFoundException("One or more selected fares do not exist");

        LocalDateTime now = LocalDateTime.now();
        Map<Long, Flight> lockedFlights = new java.util.LinkedHashMap<>();
        List<FlightSegment> allSegments = new ArrayList<>();
        for (Long flightId : flightIds.stream().sorted().toList()) {
            Flight flight = flightRepository.findByIdForUpdate(flightId)
                    .orElseThrow(() -> new ResourceNotFoundException("Flight", flightId));
            List<FlightSegment> segments = flightSegmentRepository.findByFlight_IdOrderBySequenceNumberAsc(flightId);
            validateBookableItinerary(flight, segments, now);
            expirePendingReservationsForFlight(flightId, now);
            lockedFlights.put(flightId, flight);
            allSegments.addAll(segments);
        }
        Map<Long, Map<CabinClass, Integer>> occupancyBefore = seatCapacityService.snapshot(allSegments);
        if (selections.size() == 2) {
            validateReturnJourney(lockedFlights.get(selections.get(0).flightId()), lockedFlights.get(selections.get(1).flightId()));
        }

        List<FlightFare> selectedFares = selections.stream().map(selection -> fares.get(selection.fareId())).toList();
        String currency = normalizeCurrency(selectedFares.getFirst().getCurrency());
        for (int i = 0; i < selections.size(); i++) {
            BookingDtos.ItinerarySelection selection = selections.get(i);
            FlightFare fare = selectedFares.get(i);
            if (!fare.getFlight().getId().equals(selection.flightId())) {
                throw new BusinessRuleException("Selected fare does not belong to the selected itinerary");
            }
            if (!fare.isBaseTicket()) throw new BusinessRuleException("Only the base ticket can be selected; baggage and extras are separate add-ons");
            if (fare.getPrice() == null || fare.getPrice().signum() < 0) throw new BusinessRuleException("Selected fare has an invalid price");
            if (!currency.equals(normalizeCurrency(fare.getCurrency()))) throw new BusinessRuleException("All selected fares must use the same currency");
        }

        Booking booking = new Booking();
        booking.setUser(user);
        booking.setBookingReference(generateReference());
        booking.setStatus(BookingStatus.PENDING);
        booking.setCurrency(currency);
        booking.setExpiresAt(now.plusMinutes(RESERVATION_MINUTES));
        booking.setTotalPrice(BigDecimal.ZERO);
        Booking savedBooking = bookingRepository.save(booking);

        List<Passenger> passengers = new ArrayList<>();
        for (PassengerDtos.Request passengerRequest : request.passengers()) {
            Passenger passenger = new Passenger();
            passenger.setBooking(savedBooking);
            passenger.setFirstName(passengerRequest.firstName());
            passenger.setLastName(passengerRequest.lastName());
            passenger.setDateOfBirth(passengerRequest.dateOfBirth());
            passenger.setPassportNumber(passengerRequest.passportNumber());
            passenger.setNationality(passengerRequest.nationality());
            passenger.setPhoneNumber(passengerRequest.phoneNumber());
            validatePassenger(passenger);
            passenger.setFirstName(passenger.getFirstName().trim());
            passenger.setLastName(passenger.getLastName().trim());
            passenger.setPassportNumber(AirlineService.trimToNull(passenger.getPassportNumber()));
            passenger.setNationality(AirlineService.trimToNull(passenger.getNationality()));
            passenger.setPhoneNumber(PassengerValidation.normalizePhone(passenger.getPhoneNumber()));
            passengers.add(passenger);
        }
        passengers = passengerRepository.saveAll(passengers);

        List<BookingFlight> bookingFlightRows = new ArrayList<>();
        Map<Long, BookingFlight> bookingFlightByFlightId = new java.util.HashMap<>();
        for (int i = 0; i < selections.size(); i++) {
            BookingDtos.ItinerarySelection selection = selections.get(i);
            BookingFlight row = new BookingFlight();
            row.setBooking(savedBooking);
            row.setFlight(lockedFlights.get(selection.flightId()));
            row.setFare(selectedFares.get(i));
            row.setPriceAtBooking(selectedFares.get(i).getPrice());
            bookingFlightRows.add(row);
        }
        List<BookingFlight> persistedBookingFlights = bookingFlightRepository.saveAll(bookingFlightRows);
        for (BookingFlight row : persistedBookingFlights) bookingFlightByFlightId.put(row.getFlight().getId(), row);

        List<BookingSeat> seatRows = new ArrayList<>();
        List<BookingAddon> addonRows = new ArrayList<>();
        for (BookingDtos.ItinerarySelection selection : selections) {
            BookingFlight bookingFlight = bookingFlightByFlightId.get(selection.flightId());
            List<FlightSegment> flightSegments = flightSegmentRepository.findByFlight_IdOrderBySequenceNumberAsc(selection.flightId());
            appendSelectedSeats(savedBooking, bookingFlight, selection, flightSegments, passengers, seatRows);
            appendSelectedAddons(savedBooking, bookingFlight, selection, passengers, currency, addonRows);
        }
        if (!seatRows.isEmpty()) bookingSeatRepository.saveAllAndFlush(seatRows);
        if (!addonRows.isEmpty()) bookingAddonRepository.saveAll(addonRows);
        bookingFlightRepository.flush();
        seatCapacityService.requireNoNewOverbooking(allSegments, occupancyBefore);
        return recalculateTotal(savedBooking.getId());
    }

    @Transactional
    public void expirePendingReservationsForFlight(Long flightId, LocalDateTime now) {
        for (Long bookingId : bookingFlightRepository.findExpiredPendingBookingIdsForFlight(flightId, now)) {
            expireIfOverdue(bookingId, now);
        }
    }

    /**
     * D7: when an airline or the platform cancels a flight, every active booking that contains it is cancelled
     * in the same transaction: completed payments are refunded, pending payments fail and seats are released.
     * Fare refund rules and the customer deadline do not apply, because the customer did not cancel.
     */
    @Transactional
    public int cancelBookingsForCancelledFlight(Long flightId) {
        LocalDateTime now = LocalDateTime.now();
        int cancelled = 0;
        for (Long bookingId : bookingFlightRepository.findBookingIdsByFlightId(flightId)) {
            Booking booking = bookingRepository.findByIdForUpdate(bookingId).orElse(null);
            if (booking == null || (booking.getStatus() != BookingStatus.PENDING && booking.getStatus() != BookingStatus.CONFIRMED)) continue;
            paymentRepository.findByBooking_Id(bookingId).forEach(payment -> {
                if (payment.getStatus() == PaymentStatus.COMPLETED) { payment.setStatus(PaymentStatus.REFUNDED); payment.setPaymentDate(now); }
                else if (payment.getStatus() == PaymentStatus.PENDING) { payment.setStatus(PaymentStatus.FAILED); payment.setPaymentDate(now); }
            });
            booking.setStatus(BookingStatus.CANCELLED);
            booking.setExpiresAt(null);
            if (checkinLifecycle != null) checkinLifecycle.onFlightCancelled(bookingId);
            bookingSeatRepository.deleteByBookingFlight_Booking_Id(bookingId);
            bookingRepository.save(booking);
            cancelled++;
        }
        return cancelled;
    }

    private boolean expireIfOverdue(Long bookingId, LocalDateTime now) {
        Booking booking = bookingRepository.findByIdForUpdate(bookingId).orElse(null);
        if (booking == null || booking.getStatus() != BookingStatus.PENDING || booking.getExpiresAt() == null
                || booking.getExpiresAt().isAfter(now)) return false;
        booking.setStatus(BookingStatus.EXPIRED);
        bookingSeatRepository.deleteByBookingFlight_Booking_Id(bookingId);
        paymentRepository.findByBooking_Id(bookingId).stream().filter(p -> p.getStatus() == PaymentStatus.PENDING).forEach(p -> {
            p.setStatus(PaymentStatus.FAILED);
            p.setPaymentDate(now);
        });
        bookingRepository.save(booking);
        return true;
    }

    @Transactional
    public Booking createBooking(Long userId, List<Long> fareIds, String requestedCurrency) {
        if (fareIds == null || fareIds.isEmpty()) throw new BusinessRuleException("At least one flight fare is required");
        if (fareIds.size() != new HashSet<>(fareIds).size()) throw new BusinessRuleException("A fare cannot be selected more than once");
        User user = userRepository.findById(userId).orElseThrow(() -> new ResourceNotFoundException("User", userId));
        Map<Long, FlightFare> fares = fareRepository.findAllById(fareIds).stream()
                .collect(Collectors.toMap(FlightFare::getId, Function.identity()));
        if (fares.size() != fareIds.size()) throw new ResourceNotFoundException("One or more selected flight fares do not exist");

        List<FlightFare> selected = fareIds.stream().map(fares::get).toList();
        String currency = normalizeCurrency(requestedCurrency == null ? selected.getFirst().getCurrency() : requestedCurrency);
        BigDecimal total = BigDecimal.ZERO;
        for (FlightFare fare : selected) {
            Flight flight = fare.getFlight();
            if (flight == null || !flight.isItineraryComplete()
                    || (flight.getStatus() != FlightStatus.SCHEDULED && flight.getStatus() != FlightStatus.DELAYED)) {
                throw new BusinessRuleException("A selected flight is not available for booking");
            }
            if (fare.getPrice() == null || fare.getPrice().signum() < 0) throw new BusinessRuleException("Selected fare has an invalid price");
            if (!normalizeCurrency(fare.getCurrency()).equals(currency)) throw new BusinessRuleException("All selected fares must use the same currency");
            total = total.add(fare.getPrice());
        }

        Booking booking = new Booking();
        booking.setUser(user);
        booking.setBookingReference(generateReference());
        booking.setStatus(BookingStatus.PENDING);
        booking.setCurrency(currency);
        booking.setTotalPrice(total);
        Booking saved = bookingRepository.save(booking);
        List<BookingFlight> bookingFlights = new ArrayList<>();
        for (FlightFare fare : selected) {
            BookingFlight bookingFlight = new BookingFlight();
            bookingFlight.setBooking(saved);
            bookingFlight.setFlight(fare.getFlight());
            bookingFlight.setFare(fare);
            bookingFlight.setPriceAtBooking(fare.getPrice());
            bookingFlights.add(bookingFlight);
        }
        bookingFlightRepository.saveAll(bookingFlights);
        return saved;
    }

    @Transactional
    public Booking updateStatus(Long id, BookingStatus targetStatus) {
        if (targetStatus == null) throw new BusinessRuleException("Booking status is required");
        if (targetStatus == BookingStatus.CANCELLED || targetStatus == BookingStatus.EXPIRED) {
            return transitionToTerminal(id, targetStatus);
        }
        throw new InvalidOperationException("Only payment processing can confirm a booking; pending bookings cannot be reopened");
    }

    @Transactional
    public void cancel(Long id) { transitionToTerminal(id, BookingStatus.CANCELLED); }

    /**
     * D8: a pending hold can always be released; a confirmed booking only when every fare is refundable,
     * it has a completed payment and the first departure is more than {@code booking.cancellation.deadline-hours} away.
     */
    public CancellationEligibility cancellationEligibility(Booking booking) {
        if (booking.getStatus() == BookingStatus.PENDING) return CancellationEligibility.allowed();
        if (booking.getStatus() != BookingStatus.CONFIRMED) return CancellationEligibility.blocked(NOT_ACTIVE);
        if (checkinLifecycle != null && checkinLifecycle.isCheckedIn(booking.getId())) return CancellationEligibility.blocked(CHECKED_IN);
        List<BookingFlight> legs = bookingFlightRepository.findByBooking_Id(booking.getId());
        if (legs.isEmpty() || legs.stream().anyMatch(leg -> leg.getFare() == null || !Boolean.TRUE.equals(leg.getFare().getRefundAllowed()))) {
            return CancellationEligibility.blocked(NON_REFUNDABLE_FARE);
        }
        java.time.Instant firstDeparture = legs.stream().map(BookingFlight::getFlight)
                .map(flight -> AirportTime.toInstant(flight.getDepartureTime(), flight.getOriginAirport()))
                .min(java.util.Comparator.naturalOrder()).orElseThrow();
        if (!java.time.Instant.now().plus(Duration.ofHours(cancellationDeadlineHours)).isBefore(firstDeparture)) {
            return CancellationEligibility.blocked(DEADLINE_PASSED);
        }
        boolean paid = paymentRepository.findByBooking_Id(booking.getId()).stream()
                .anyMatch(payment -> payment.getStatus() == PaymentStatus.COMPLETED);
        return paid ? CancellationEligibility.allowed() : CancellationEligibility.blocked(NOT_PAID);
    }

    /** Customer-facing booking summary, including whether the customer may cancel it now and the check-in per direction. */
    public BookingDtos.SummaryResponse summary(Booking booking) {
        return summaries(List.of(booking)).getFirst();
    }

    /** Summaries of many bookings; the check-in part is loaded in batches ({@code CheckinSummaryService}). */
    public List<BookingDtos.SummaryResponse> summaries(List<Booking> bookings) {
        java.util.Map<Long, List<com.flightplatform.backend.dto.CheckinDtos.DirectionSummary>> checkin =
                checkinSummaryService == null ? java.util.Map.of() : checkinSummaryService.summaries(bookings);
        return bookings.stream().map(booking -> {
            CancellationEligibility eligibility = cancellationEligibility(booking);
            return com.flightplatform.backend.dto.DtoMapper.booking(booking, eligibility.cancellable(), eligibility.blockedReason(),
                    routeSummary(booking), checkin.get(booking.getId()));
        }).toList();
    }

    /** C-12: where and when the trip starts; C-11: whether it was cancelled because the airline cancelled a flight. */
    private BookingDtos.RouteSummary routeSummary(Booking booking) {
        List<Flight> flights = bookingFlightRepository.findByBooking_Id(booking.getId()).stream()
                .map(BookingFlight::getFlight).filter(Objects::nonNull)
                .sorted(java.util.Comparator.comparing(Flight::getDepartureTime, java.util.Comparator.nullsLast(java.util.Comparator.naturalOrder())))
                .toList();
        if (flights.isEmpty()) return null;
        Flight first = flights.getFirst();
        boolean cancelledByAirline = booking.getStatus() == BookingStatus.CANCELLED
                && flights.stream().anyMatch(flight -> flight.getStatus() == FlightStatus.CANCELLED);
        return new BookingDtos.RouteSummary(first.getOriginAirport().getIataCode(), first.getDestinationAirport().getIataCode(),
                first.getDepartureTime(), flights.size() == 2, cancelledByAirline);
    }

    /**
     * C-09: prices a booking request with the same rules as {@link #createBooking(Long, BookingDtos.CreateRequest)}
     * (fares, return journey, seats on the right aircraft, add-on rules and per-flight prices) without locking or
     * saving anything. Seat availability is checked only when the booking is created.
     */
    public BookingDtos.QuoteResponse quote(BookingDtos.CreateRequest request) {
        if (request == null || request.passengers() == null || request.passengers().isEmpty()
                || request.passengers().size() > MAX_PASSENGERS || request.itineraries() == null
                || request.itineraries().isEmpty() || request.itineraries().size() > 2) {
            throw new BusinessRuleException("A booking requires one to nine passengers and one or two itineraries");
        }
        int passengerCount = request.passengers().size();
        List<BookingDtos.ItinerarySelection> selections = request.itineraries();
        if (selections.stream().map(BookingDtos.ItinerarySelection::flightId).distinct().count() != selections.size()) {
            throw new BusinessRuleException("Each itinerary must be selected only once");
        }
        LocalDateTime now = LocalDateTime.now();
        List<Flight> flights = new ArrayList<>();
        String currency = null;
        List<BookingDtos.QuoteLine> lines = new ArrayList<>();
        for (BookingDtos.ItinerarySelection selection : selections) {
            Flight flight = flightRepository.findById(selection.flightId()).orElseThrow(() -> new ResourceNotFoundException("Flight", selection.flightId()));
            List<FlightSegment> segments = flightSegmentRepository.findByFlight_IdOrderBySequenceNumberAsc(flight.getId());
            validateBookableItinerary(flight, segments, now);
            FlightFare fare = fareRepository.findById(selection.fareId()).orElseThrow(() -> new ResourceNotFoundException("Flight fare", selection.fareId()));
            if (!fare.getFlight().getId().equals(flight.getId())) throw new BusinessRuleException("Selected fare does not belong to the selected itinerary");
            if (!fare.isBaseTicket()) throw new BusinessRuleException("Only the base ticket can be selected; baggage and extras are separate add-ons");
            if (fare.getPrice() == null || fare.getPrice().signum() < 0) throw new BusinessRuleException("Selected fare has an invalid price");
            String fareCurrency = normalizeCurrency(fare.getCurrency());
            if (currency == null) currency = fareCurrency;
            else if (!currency.equals(fareCurrency)) throw new BusinessRuleException("All selected fares must use the same currency");
            flights.add(flight);
            String route = flight.getOriginAirport().getIataCode() + "→" + flight.getDestinationAirport().getIataCode();
            lines.add(new BookingDtos.QuoteLine("FARE", fare.getFareName() + " " + route + " × " + passengerCount, flight.getId(), null,
                    fare.getPrice().multiply(BigDecimal.valueOf(passengerCount))));

            Set<Integer> priorityPassengers = priorityPassengerIndexes(selection);
            for (SeatPick pick : seatPicks(selection, segments, passengerCount)) {
                BigDecimal price = SeatPricing.price(pick.seat(), priorityPassengers.contains(pick.passengerIndex()));
                if (price.signum() > 0) {
                    lines.add(new BookingDtos.QuoteLine("SEAT", "Seat " + pick.seat().getSeatNumber() + " · " + pick.segment().getFlightNumber(),
                            flight.getId(), pick.passengerIndex(), price));
                }
            }
            if (selection.addons() != null) {
                Set<String> uniqueLines = new HashSet<>();
                for (BookingDtos.AddonSelection selected : selection.addons()) {
                    Addon addon = addonRepository.findById(selected.addonId()).orElseThrow(() -> new ResourceNotFoundException("Add-on", selected.addonId()));
                    AddonRules.validateSelection(addon, selected.quantity(), selected.passengerIndex() != null);
                    if (selected.passengerIndex() < 0 || selected.passengerIndex() >= passengerCount) {
                        throw new BusinessRuleException("Add-on passenger index is outside this booking");
                    }
                    if (!uniqueLines.add(selected.addonId() + ":" + selected.passengerIndex())) {
                        throw new BusinessRuleException("An add-on may only be selected once per passenger and itinerary");
                    }
                    FlightAddonPrice offer = flightAddonPriceRepository.findByFlight_IdAndAddon_Id(flight.getId(), addon.getId())
                            .orElseThrow(() -> new BusinessRuleException("This add-on is not available for the selected itinerary"));
                    if (!normalizeCurrency(offer.getCurrency()).equals(currency)) throw new BusinessRuleException("Add-on currency must match the selected fares");
                    lines.add(new BookingDtos.QuoteLine("ADDON", addon.getName() + (selected.quantity() > 1 ? " × " + selected.quantity() : ""),
                            flight.getId(), selected.passengerIndex(), offer.getPrice().multiply(BigDecimal.valueOf(selected.quantity()))));
                }
            }
        }
        if (flights.size() == 2) validateReturnJourney(flights.get(0), flights.get(1));
        BigDecimal total = lines.stream().map(BookingDtos.QuoteLine::amount).reduce(BigDecimal.ZERO, BigDecimal::add);
        return new BookingDtos.QuoteResponse(currency, List.copyOf(lines), total);
    }

    /**
     * D6: marks every overdue pending hold as EXPIRED, releases its seats and fails its pending payments.
     * Called periodically by {@link BookingExpirationJob}; each booking is locked before it changes.
     */
    @Transactional
    public int expireOverdueReservations() {
        LocalDateTime now = LocalDateTime.now();
        int expired = 0;
        for (Long bookingId : bookingRepository.findIdsByStatusAndExpiresAtNotAfter(BookingStatus.PENDING, now)) {
            if (expireIfOverdue(bookingId, now)) expired++;
        }
        return expired;
    }

    @Transactional
    public Booking recalculateTotal(Long id) {
        Booking booking = bookingRepository.findByIdForUpdate(id).orElseThrow(() -> new ResourceNotFoundException("Booking", id));
        if (booking.getStatus() != BookingStatus.PENDING) throw new InvalidOperationException("Only pending bookings can change their total");
        if (paymentRepository.existsByBooking_IdAndStatus(id, PaymentStatus.PENDING)) {
            throw new InvalidOperationException("Booking selections cannot change while a payment is pending");
        }
        long passengerCount = passengerRepository.countByBooking_Id(id);
        BigDecimal total = bookingFlightRepository.findByBooking_Id(id).stream()
                .map(BookingFlight::getPriceAtBooking).filter(Objects::nonNull)
                .map(price -> price.multiply(BigDecimal.valueOf(passengerCount))).reduce(BigDecimal.ZERO, BigDecimal::add);
        total = total.add(bookingSeatRepository.findByBookingFlight_Booking_Id(id).stream()
                .map(BookingSeat::getSeatPrice).filter(java.util.Objects::nonNull).reduce(BigDecimal.ZERO, BigDecimal::add));
        total = total.add(bookingAddonRepository.findByBookingFlight_Booking_Id(id).stream()
                .map(addon -> addon.getPriceAtBooking().multiply(BigDecimal.valueOf(addon.getQuantity() == null ? 1 : addon.getQuantity())))
                .reduce(BigDecimal.ZERO, BigDecimal::add));
        booking.setTotalPrice(total);
        return bookingRepository.save(booking);
    }

    private void appendSelectedSeats(Booking booking, BookingFlight bookingFlight,
            BookingDtos.ItinerarySelection selection, List<FlightSegment> segments,
            List<Passenger> passengers, List<BookingSeat> target) {
        List<SeatPick> picks = seatPicks(selection, segments, passengers.size());
        if (picks.isEmpty()) return;
        List<Long> segmentIds = segments.stream().map(FlightSegment::getId).toList();
        Map<Long, Set<Long>> occupiedBySegment = bookingSeatRepository.findByFlightSegment_IdIn(segmentIds).stream()
                .collect(Collectors.groupingBy(seat -> seat.getFlightSegment().getId(),
                        Collectors.mapping(seat -> seat.getAircraftSeat().getId(), Collectors.toSet())));
        Set<Integer> priorityPassengers = priorityPassengerIndexes(selection);
        for (SeatPick pick : picks) {
            if (occupiedBySegment.getOrDefault(pick.segment().getId(), Set.of()).contains(pick.seat().getId())) {
                throw new BusinessRuleException("Selected seat is no longer available");
            }
            BookingSeat bookingSeat = new BookingSeat();
            bookingSeat.setBookingFlight(bookingFlight);
            bookingSeat.setFlight(bookingFlight.getFlight());
            bookingSeat.setFlightSegment(pick.segment());
            bookingSeat.setPassenger(passengers.get(pick.passengerIndex()));
            bookingSeat.setAircraftSeat(pick.seat());
            bookingSeat.setSeatPrice(SeatPricing.price(pick.seat(), priorityPassengers.contains(pick.passengerIndex())));
            target.add(bookingSeat);
        }
    }

    private record SeatPick(FlightSegment segment, int passengerIndex, AircraftSeat seat) { }

    /**
     * Check-in phase 1: seats are optional. Each segment may be listed at most once and each passenger may receive at
     * most one seat per segment; the seat must be on the segment's aircraft and chosen only once.
     */
    private List<SeatPick> seatPicks(BookingDtos.ItinerarySelection selection, List<FlightSegment> segments, int passengerCount) {
        if (selection.segments() == null || selection.segments().isEmpty()) return List.of();
        Map<Long, FlightSegment> segmentById = segments.stream().collect(Collectors.toMap(FlightSegment::getId, Function.identity()));
        Set<Long> seenSegments = new HashSet<>();
        List<SeatPick> picks = new ArrayList<>();
        for (BookingDtos.SegmentSelection segmentSelection : selection.segments()) {
            FlightSegment segment = segmentById.get(segmentSelection.segmentId());
            if (segment == null) throw new BusinessRuleException("Selected segment does not belong to the selected itinerary");
            if (!seenSegments.add(segment.getId())) throw new BusinessRuleException("A segment may only be selected once");
            if (segmentSelection.seats() == null) continue;
            Set<Integer> seatedPassengers = new HashSet<>();
            Set<Long> chosenSeats = new HashSet<>();
            for (BookingDtos.SeatSelection seatSelection : segmentSelection.seats()) {
                Integer passengerIndex = seatSelection.passengerIndex();
                if (passengerIndex == null || passengerIndex < 0 || passengerIndex >= passengerCount || !seatedPassengers.add(passengerIndex)) {
                    throw new BusinessRuleException("Each passenger may receive at most one seat per segment");
                }
                AircraftSeat seat = aircraftSeatRepository.findById(seatSelection.aircraftSeatId())
                        .orElseThrow(() -> new ResourceNotFoundException("Aircraft seat", seatSelection.aircraftSeatId()));
                if (!seat.getAircraft().getId().equals(segment.getAircraft().getId())) {
                    throw new BusinessRuleException("Selected seat does not belong to the aircraft on this segment");
                }
                if (!chosenSeats.add(seat.getId())) throw new BusinessRuleException("Selected seat is no longer available");
                picks.add(new SeatPick(segment, passengerIndex, seat));
            }
        }
        return picks;
    }

    /** Passengers (by index) who buy Priority Boarding for this direction in the same request (D-CI-2). */
    private Set<Integer> priorityPassengerIndexes(BookingDtos.ItinerarySelection selection) {
        if (selection.addons() == null || selection.addons().isEmpty()) return Set.of();
        Set<Long> priorityIds = addonRepository.findAllById(selection.addons().stream().map(BookingDtos.AddonSelection::addonId)
                        .filter(Objects::nonNull).distinct().toList()).stream()
                .filter(SeatPricing::isPriorityBoarding).map(Addon::getId).collect(Collectors.toSet());
        return selection.addons().stream().filter(a -> priorityIds.contains(a.addonId()) && a.passengerIndex() != null)
                .map(BookingDtos.AddonSelection::passengerIndex).collect(Collectors.toSet());
    }

    private void appendSelectedAddons(Booking booking, BookingFlight bookingFlight,
            BookingDtos.ItinerarySelection selection, List<Passenger> passengers,
            String currency, List<BookingAddon> target) {
        if (selection.addons() == null || selection.addons().isEmpty()) return;
        List<Long> addonIds = selection.addons().stream().map(BookingDtos.AddonSelection::addonId).distinct().toList();
        Map<Long, Addon> addons = addonRepository.findAllById(addonIds).stream()
                .collect(Collectors.toMap(Addon::getId, Function.identity()));
        if (addons.size() != addonIds.size()) throw new ResourceNotFoundException("One or more selected add-ons do not exist");
        Set<String> uniqueLines = new HashSet<>();
        for (BookingDtos.AddonSelection selected : selection.addons()) {
            Addon addon = addons.get(selected.addonId());
            AddonRules.validateSelection(addon, selected.quantity(), selected.passengerIndex() != null);
            if (selected.passengerIndex() < 0 || selected.passengerIndex() >= passengers.size()) {
                throw new BusinessRuleException("Add-on passenger index is outside this booking");
            }
            String key = selected.addonId() + ":" + selected.passengerIndex();
            if (!uniqueLines.add(key)) throw new BusinessRuleException("An add-on may only be selected once per passenger and itinerary");
            FlightAddonPrice offer = flightAddonPriceRepository == null ? null
                    : flightAddonPriceRepository.findByFlight_IdAndAddon_Id(bookingFlight.getFlight().getId(), addon.getId()).orElse(null);
            if (offer == null) {
                throw new BusinessRuleException("This add-on is not available for the selected itinerary");
            }
            BigDecimal snapshotPrice = offer.getPrice();
            String offerCurrency = offer.getCurrency();
            if (!normalizeCurrency(offerCurrency).equals(currency)) throw new BusinessRuleException("Add-on currency must match the selected fares");
            BookingAddon line = new BookingAddon();
            line.setBookingFlight(bookingFlight);
            line.setPassenger(selected.passengerIndex() == null ? null : passengers.get(selected.passengerIndex()));
            line.setAddon(addon);
            line.setQuantity(selected.quantity());
            line.setPriceAtBooking(snapshotPrice);
            target.add(line);
        }
    }

    /**
     * A booking with two itineraries is an outbound + return journey: the return goes back between the same
     * airports (or the same cities) and departs at least 30 minutes after the outbound arrives (real instants).
     */
    private static void validateReturnJourney(Flight outbound, Flight inbound) {
        if (!sameAirportOrCity(inbound.getOriginAirport(), outbound.getDestinationAirport())
                || !sameAirportOrCity(inbound.getDestinationAirport(), outbound.getOriginAirport())) {
            throw new BusinessRuleException("The return itinerary must travel back from the outbound destination to its origin");
        }
        java.time.Instant outboundArrival = AirportTime.toInstant(outbound.getArrivalTime(), outbound.getDestinationAirport());
        java.time.Instant returnDeparture = AirportTime.toInstant(inbound.getDepartureTime(), inbound.getOriginAirport());
        if (returnDeparture.isBefore(outboundArrival.plus(Duration.ofMinutes(MIN_RETURN_GAP_MINUTES)))) {
            throw new BusinessRuleException("The return itinerary must depart after the outbound itinerary arrives");
        }
    }

    private static boolean sameAirportOrCity(Airport left, Airport right) {
        if (left == null || right == null) return false;
        if (Objects.equals(left.getId(), right.getId())) return true;
        return left.getCity() != null && left.getCity().trim().equalsIgnoreCase(right.getCity() == null ? "" : right.getCity().trim())
                && left.getCountry() != null && left.getCountry().trim().equalsIgnoreCase(right.getCountry() == null ? "" : right.getCountry().trim());
    }

    /** Passenger, seat and add-on changes are allowed only while the 15-minute hold is still active. */
    static void requireEditableHold(Booking booking, String subject) {
        if (booking.getStatus() != BookingStatus.PENDING) {
            throw new InvalidOperationException(subject + " can only be changed on pending bookings");
        }
        if (booking.getExpiresAt() != null && !booking.getExpiresAt().isAfter(LocalDateTime.now())) {
            throw new InvalidOperationException("Booking reservation has expired; create a new booking");
        }
    }

    private static void validateBookableItinerary(Flight flight, List<FlightSegment> segments, LocalDateTime now) {
        if (!flight.isItineraryComplete() || (flight.getStatus() != FlightStatus.SCHEDULED && flight.getStatus() != FlightStatus.DELAYED)
                || flight.getDepartureTime() == null || !AirportTime.toInstant(flight.getDepartureTime(), flight.getOriginAirport()).isAfter(java.time.Instant.now())
                || segments == null || segments.isEmpty() || flight.getNumberOfStops() == null
                || flight.getNumberOfStops() != segments.size() - 1) {
            throw new BusinessRuleException("Selected itinerary is past, incomplete, or unavailable");
        }
        for (int i = 0; i < segments.size(); i++) {
            FlightSegment segment = segments.get(i);
            if (segment.getSequenceNumber() == null || segment.getSequenceNumber() != i + 1
                    || segment.getOriginAirport() == null || segment.getDestinationAirport() == null
                    || segment.getAircraft() == null || segment.getDepartureTime() == null || segment.getArrivalTime() == null
                    || AirportTime.durationMinutes(segment.getDepartureTime(), segment.getOriginAirport(), segment.getArrivalTime(), segment.getDestinationAirport()) <= 0
                    || segment.getOriginAirport().getId().equals(segment.getDestinationAirport().getId())) {
                throw new BusinessRuleException("Selected itinerary contains an invalid segment");
            }
            if (i > 0) {
                FlightSegment previous = segments.get(i - 1);
                if (!previous.getDestinationAirport().getId().equals(segment.getOriginAirport().getId())) {
                    throw new BusinessRuleException("Itinerary segments do not connect at the same airport");
                }
                long connectionMinutes = AirportTime.connectionMinutes(previous.getArrivalTime(), previous.getDestinationAirport(), segment.getDepartureTime());
                if (connectionMinutes < 30 || connectionMinutes > 1440) throw new BusinessRuleException("Itinerary has an invalid connection time");
            }
        }
        FlightSegment first = segments.getFirst(), last = segments.getLast();
        if (flight.getOriginAirport() == null || flight.getDestinationAirport() == null
                || !flight.getOriginAirport().getId().equals(first.getOriginAirport().getId())
                || !flight.getDestinationAirport().getId().equals(last.getDestinationAirport().getId())
                || !flight.getDepartureTime().equals(first.getDepartureTime()) || !flight.getArrivalTime().equals(last.getArrivalTime())) {
            throw new BusinessRuleException("Itinerary summary does not match its segments");
        }
    }

    private static void validatePassenger(Passenger passenger) {
        AirlineService.requireText(passenger.getFirstName(), "Passenger first name");
        AirlineService.requireText(passenger.getLastName(), "Passenger last name");
        PassengerValidation.validateDateOfBirth(passenger.getDateOfBirth());
        PassengerValidation.normalizePhone(passenger.getPhoneNumber());
    }

    private Booking transitionToTerminal(Long id, BookingStatus status) {
        Booking booking = bookingRepository.findByIdForUpdate(id).orElseThrow(() -> new ResourceNotFoundException("Booking", id));
        if (status == BookingStatus.EXPIRED && booking.getStatus() != BookingStatus.PENDING) {
            throw new InvalidOperationException("Only pending bookings can expire");
        }
        if (status == BookingStatus.CANCELLED && booking.getStatus() == BookingStatus.CONFIRMED) {
            CancellationEligibility eligibility = cancellationEligibility(booking);
            if (!eligibility.cancellable()) {
                throw new InvalidOperationException(switch (eligibility.blockedReason()) {
                    case NON_REFUNDABLE_FARE -> "Confirmed booking contains a non-refundable fare";
                    case DEADLINE_PASSED -> "Refundable bookings can be cancelled only until "
                            + cancellationDeadlineHours + " hours before departure";
                    case NOT_PAID -> "Confirmed booking has no completed payment to refund";
                    case CHECKED_IN -> "[CHECKED_IN] After online check-in the booking can no longer be cancelled with a refund";
                    default -> "This booking can no longer be cancelled";
                });
            }
            List<Payment> completedPayments = paymentRepository.findByBooking_Id(id).stream()
                    .filter(payment -> payment.getStatus() == PaymentStatus.COMPLETED).toList();
            completedPayments.forEach(payment -> {
                payment.setStatus(PaymentStatus.REFUNDED);
                payment.setPaymentDate(java.time.LocalDateTime.now());
            });
        } else if (booking.getStatus() != BookingStatus.PENDING) {
            throw new InvalidOperationException("Only pending bookings or refundable confirmed bookings can be cancelled");
        }
        booking.setStatus(status);
        if (checkinLifecycle != null) checkinLifecycle.onBookingCancelled(id);
        bookingSeatRepository.deleteByBookingFlight_Booking_Id(id);
        paymentRepository.findByBooking_Id(id).stream().filter(payment -> payment.getStatus() == PaymentStatus.PENDING).forEach(payment -> {
            payment.setStatus(PaymentStatus.FAILED);
            payment.setPaymentDate(java.time.LocalDateTime.now());
        });
        return bookingRepository.save(booking);
    }

    private String generateReference() {
        String reference;
        do { reference = UUID.randomUUID().toString().replace("-", "").substring(0, 20).toUpperCase(Locale.ROOT); }
        while (bookingRepository.existsByBookingReference(reference));
        return reference;
    }

    private static String normalizeCurrency(String currency) {
        String result = currency == null || currency.isBlank() ? "EUR" : currency.trim().toUpperCase(Locale.ROOT);
        if (result.length() != 3) throw new BusinessRuleException("Currency must contain exactly three characters");
        return result;
    }
}
