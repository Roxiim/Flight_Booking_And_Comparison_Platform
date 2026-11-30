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
    @org.springframework.beans.factory.annotation.Autowired
    private FlightAddonPriceRepository flightAddonPriceRepository;
    private static final int RESERVATION_MINUTES = 15;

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

    /** Creates a complete pending booking and holds every selected segment seat atomically. */
    @Transactional
    public Booking createBooking(Long userId, BookingDtos.CreateRequest request) {
        if (request == null || request.passengers() == null || request.passengers().isEmpty()
                || request.passengers().size() > 9 || request.itineraries() == null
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
        for (Long flightId : flightIds.stream().sorted().toList()) {
            Flight flight = flightRepository.findByIdForUpdate(flightId)
                    .orElseThrow(() -> new ResourceNotFoundException("Flight", flightId));
            List<FlightSegment> segments = flightSegmentRepository.findByFlight_IdOrderBySequenceNumberAsc(flightId);
            validateBookableItinerary(flight, segments, now);
            expirePendingReservationsForFlight(flightId, now);
            lockedFlights.put(flightId, flight);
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
        return recalculateTotal(savedBooking.getId());
    }

    @Transactional
    public void expirePendingReservationsForFlight(Long flightId, LocalDateTime now) {
        for (Long bookingId : bookingFlightRepository.findExpiredPendingBookingIdsForFlight(flightId, now)) {
            Booking booking = bookingRepository.findByIdForUpdate(bookingId).orElse(null);
            if (booking == null || booking.getStatus() != BookingStatus.PENDING || booking.getExpiresAt() == null
                    || booking.getExpiresAt().isAfter(now)) continue;
            booking.setStatus(BookingStatus.EXPIRED);
            bookingSeatRepository.deleteByBookingFlight_Booking_Id(bookingId);
            paymentRepository.findByBooking_Id(bookingId).stream().filter(p -> p.getStatus() == PaymentStatus.PENDING).forEach(p -> {
                p.setStatus(PaymentStatus.FAILED);
                p.setPaymentDate(now);
            });
            bookingRepository.save(booking);
        }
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
        if (selection.segments() == null || selection.segments().size() != segments.size()) {
            throw new BusinessRuleException("Select one seat for every passenger on every itinerary segment");
        }
        Map<Long, BookingDtos.SegmentSelection> chosenBySegment = selection.segments().stream()
                .collect(Collectors.toMap(BookingDtos.SegmentSelection::segmentId, Function.identity(), (left, right) -> {
                    throw new BusinessRuleException("A segment may only be selected once");
                }));
        if (chosenBySegment.size() != segments.size()) throw new BusinessRuleException("Seat selections must cover every itinerary segment");
        List<Long> segmentIds = segments.stream().map(FlightSegment::getId).toList();
        Set<Long> selectedSeatIds = selection.segments().stream().flatMap(s -> s.seats().stream())
                .map(BookingDtos.SeatSelection::aircraftSeatId).collect(Collectors.toSet());
        Map<Long, AircraftSeat> seatById = aircraftSeatRepository.findAllById(selectedSeatIds).stream()
                .collect(Collectors.toMap(AircraftSeat::getId, Function.identity()));
        if (seatById.size() != selectedSeatIds.size()) throw new ResourceNotFoundException("One or more selected aircraft seats do not exist");
        Map<Long, Set<Long>> occupiedBySegment = bookingSeatRepository.findByFlightSegment_IdIn(segmentIds).stream()
                .collect(Collectors.groupingBy(seat -> seat.getFlightSegment().getId(),
                        Collectors.mapping(seat -> seat.getAircraftSeat().getId(), Collectors.toSet())));

        for (FlightSegment segment : segments) {
            BookingDtos.SegmentSelection segmentSelection = chosenBySegment.get(segment.getId());
            if (segmentSelection == null || segmentSelection.seats().size() != passengers.size()) {
                throw new BusinessRuleException("Select exactly one seat per passenger for every segment");
            }
            Set<Integer> assignedPassengerIndexes = new HashSet<>();
            Set<Long> selectedOnSegment = new HashSet<>();
            for (BookingDtos.SeatSelection seatSelection : segmentSelection.seats()) {
                int passengerIndex = seatSelection.passengerIndex();
                if (passengerIndex < 0 || passengerIndex >= passengers.size() || !assignedPassengerIndexes.add(passengerIndex)) {
                    throw new BusinessRuleException("Each passenger must receive exactly one seat per segment");
                }
                AircraftSeat seat = seatById.get(seatSelection.aircraftSeatId());
                if (seat == null) throw new ResourceNotFoundException("Aircraft seat", seatSelection.aircraftSeatId());
                if (!seat.getAircraft().getId().equals(segment.getAircraft().getId())) {
                    throw new BusinessRuleException("Selected seat does not belong to the aircraft on this segment");
                }
                if (!selectedOnSegment.add(seat.getId()) || occupiedBySegment.getOrDefault(segment.getId(), Set.of()).contains(seat.getId())) {
                    throw new BusinessRuleException("Selected seat is no longer available");
                }
                BookingSeat bookingSeat = new BookingSeat();
                bookingSeat.setBookingFlight(bookingFlight);
                bookingSeat.setFlight(bookingFlight.getFlight());
                bookingSeat.setFlightSegment(segment);
                bookingSeat.setPassenger(passengers.get(passengerIndex));
                bookingSeat.setAircraftSeat(seat);
                bookingSeat.setSeatPrice(seat.getAdditionalPrice());
                target.add(bookingSeat);
            }
            if (assignedPassengerIndexes.size() != passengers.size()) {
                throw new BusinessRuleException("Each passenger must receive exactly one seat per segment");
            }
        }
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
            if (selected.quantity() == null || selected.quantity() <= 0) throw new BusinessRuleException("Add-on quantity must be positive");
            if (selected.passengerIndex() != null && (selected.passengerIndex() < 0 || selected.passengerIndex() >= passengers.size())) {
                throw new BusinessRuleException("Add-on passenger index is outside this booking");
            }
            String key = selected.addonId() + ":" + selected.passengerIndex();
            if (!uniqueLines.add(key)) throw new BusinessRuleException("An add-on may only be selected once per passenger and itinerary");
            Addon addon = addons.get(selected.addonId());
            if (addon.getAddonType() == AddonType.BAGGAGE && selected.passengerIndex() == null) {
                throw new BusinessRuleException("Checked baggage must be selected for a specific passenger");
            }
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
            List<BookingFlight> legs = bookingFlightRepository.findByBooking_Id(id);
            if (legs.isEmpty() || legs.stream().anyMatch(leg -> !Boolean.TRUE.equals(leg.getFare().getRefundAllowed()))) {
                throw new InvalidOperationException("Confirmed booking contains a non-refundable fare");
            }
            List<Payment> completedPayments = paymentRepository.findByBooking_Id(id).stream()
                    .filter(payment -> payment.getStatus() == PaymentStatus.COMPLETED).toList();
            if (completedPayments.isEmpty()) throw new InvalidOperationException("Confirmed booking has no completed payment to refund");
            completedPayments.forEach(payment -> {
                payment.setStatus(PaymentStatus.REFUNDED);
                payment.setPaymentDate(java.time.LocalDateTime.now());
            });
        } else if (booking.getStatus() != BookingStatus.PENDING) {
            throw new InvalidOperationException("Only pending bookings or refundable confirmed bookings can be cancelled");
        }
        booking.setStatus(status);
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
