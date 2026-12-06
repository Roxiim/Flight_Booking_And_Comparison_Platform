package com.flightplatform.backend.service.checkin;

import com.flightplatform.backend.dto.CheckinDtos;
import com.flightplatform.backend.entity.*;
import com.flightplatform.backend.exception.ResourceNotFoundException;
import com.flightplatform.backend.repository.*;
import com.flightplatform.backend.service.AddonCodes;
import com.flightplatform.backend.service.AirportTime;
import com.flightplatform.backend.service.SeatPricing;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.*;
import java.util.stream.Collectors;

import static com.flightplatform.backend.service.checkin.CheckinAccess.conflict;
import static com.flightplatform.backend.service.checkin.CheckinAccess.rule;

/**
 * Online check-in per direction (docs/features/checkin-design.md): window overview, session start and resume,
 * passenger confirmation with the travel document (§4.2–§4.3), the seat map of a segment and abandoning a session.
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class CheckinService {
    private static final Set<String> ISO_COUNTRIES = Set.of(Locale.getISOCountries());

    private final CheckinAccess access;
    private final CheckinOrderService orderService;
    private final BookingRepository bookingRepository;
    private final BookingFlightRepository bookingFlightRepository;
    private final FlightRepository flightRepository;
    private final UserRepository userRepository;
    private final BookingSeatRepository bookingSeatRepository;
    private final BookingAddonRepository bookingAddonRepository;
    private final AircraftSeatRepository aircraftSeatRepository;
    private final FlightAddonPriceRepository flightAddonPriceRepository;
    private final CheckinRepository checkinRepository;
    private final CheckinPassengerRepository checkinPassengerRepository;

    public record Started(Checkin checkin, boolean created) { }

    // ---------- overview

    public List<CheckinDtos.DirectionStatus> overview(Long bookingId) {
        if (!bookingRepository.existsById(bookingId)) throw new ResourceNotFoundException("Booking", bookingId);
        List<BookingFlight> directions = bookingFlightRepository.findByBooking_Id(bookingId).stream()
                .sorted(Comparator.comparing(access::departure)).toList();
        List<CheckinDtos.DirectionStatus> result = new ArrayList<>();
        for (int index = 0; index < directions.size(); index++) {
            BookingFlight direction = directions.get(index);
            Checkin checkin = checkinRepository.findByBookingFlight_Id(direction.getId()).orElse(null);
            CheckinWindow.Result window = access.window(direction, checkin);
            FlightSegment first = access.segments(direction).getFirst();
            Airport origin = first.getOriginAirport();
            result.add(new CheckinDtos.DirectionStatus(direction.getId(), index == 0 ? "OUTBOUND" : "RETURN", direction.getFlight().getId(),
                    origin.getIataCode(), access.segments(direction).getLast().getDestinationAirport().getIataCode(), first.getDepartureTime(),
                    window.opensAt(), window.closesAt(), AirportTime.atAirport(window.opensAt(), origin),
                    AirportTime.atAirport(window.closesAt(), origin), window.priorityWindow(), window.state().name(),
                    window.blockedReason(), checkin == null ? null : checkin.getId()));
        }
        return result;
    }

    // ---------- session

    /** Starts the check-in of a direction, resumes the open session, or reopens an abandoned one (data kept). */
    @Transactional
    public Started start(Long bookingId, Long bookingFlightId, Long userId) {
        BookingFlight direction = bookingFlightRepository.findById(bookingFlightId)
                .filter(row -> row.getBooking().getId().equals(bookingId))
                .orElseThrow(() -> new ResourceNotFoundException("Booking flight", bookingFlightId));
        flightRepository.findByIdForUpdate(direction.getFlight().getId())
                .orElseThrow(() -> new ResourceNotFoundException("Flight", direction.getFlight().getId()));
        Booking booking = bookingRepository.findByIdForUpdate(bookingId).orElseThrow(() -> new ResourceNotFoundException("Booking", bookingId));
        Checkin existing = checkinRepository.findByBookingFlight_Id(bookingFlightId)
                .flatMap(row -> checkinRepository.findByIdForUpdate(row.getId())).orElse(null);
        CheckinWindow.Result window = access.window(direction, existing);
        if (!window.open()) throw access.closed(window);

        java.time.LocalDateTime now = access.now();
        java.time.LocalDateTime expires = now.plusMinutes(access.properties().sessionMinutes());
        if (existing != null) {
            if (existing.getStatus() == CheckinStatus.IN_PROGRESS && existing.getExpiresAt().isAfter(now)) {
                existing.setExpiresAt(expires);
                return new Started(existing, false);
            }
            orderService.discardDraft(existing);
            existing.setStatus(CheckinStatus.IN_PROGRESS);
            existing.setStartedAt(now);
            existing.setExpiresAt(expires);
            ensurePassengerRows(existing, booking);
            return new Started(existing, false);
        }
        Checkin checkin = new Checkin();
        checkin.setBooking(booking);
        checkin.setBookingFlight(direction);
        checkin.setStatus(CheckinStatus.IN_PROGRESS);
        checkin.setStartedBy(userRepository.getReferenceById(userId));
        checkin.setStartedAt(now);
        checkin.setExpiresAt(expires);
        checkin = checkinRepository.save(checkin);
        ensurePassengerRows(checkin, booking);
        return new Started(checkin, true);
    }

    private void ensurePassengerRows(Checkin checkin, Booking booking) {
        Set<Long> present = checkinPassengerRepository.findByCheckin_Id(checkin.getId()).stream()
                .map(row -> row.getPassenger().getId()).collect(Collectors.toSet());
        for (Passenger passenger : access.passengers(booking.getId())) {
            if (present.contains(passenger.getId())) continue;
            CheckinPassenger row = new CheckinPassenger();
            row.setCheckin(checkin);
            row.setPassenger(passenger);
            checkinPassengerRepository.save(row);
        }
    }

    /** Abandons an open session: its cart is discarded and held seats are released (§5). */
    @Transactional
    public void abandon(Long checkinId) {
        CheckinAccess.Context context = access.lock(checkinId);
        Checkin checkin = context.checkin();
        if (checkin.getStatus() == CheckinStatus.COMPLETED) throw conflict("ALREADY_CHECKED_IN", "A completed check-in cannot be abandoned");
        if (checkin.getStatus() != CheckinStatus.IN_PROGRESS) throw conflict("SESSION_EXPIRED", "This check-in session is not active");
        orderService.discardDraft(checkin);
        checkin.setStatus(CheckinStatus.ABANDONED);
    }

    public CheckinDtos.Session session(Long checkinId) {
        Checkin checkin = access.find(checkinId);
        BookingFlight direction = checkin.getBookingFlight();
        Booking booking = checkin.getBooking();
        List<FlightSegment> segments = access.segments(direction);
        List<Passenger> passengers = access.passengers(booking.getId());
        boolean documentRequired = CheckinAccess.documentRequired(segments);
        Set<Long> priority = access.priorityPassengerIds(direction.getId());
        Map<Long, CheckinPassenger> confirmations = checkinPassengerRepository.findByCheckin_Id(checkinId).stream()
                .collect(Collectors.toMap(row -> row.getPassenger().getId(), row -> row));

        List<CheckinDtos.PassengerView> passengerViews = passengers.stream().map(p -> passengerView(p, confirmations.get(p.getId()),
                documentRequired, priority.contains(p.getId()))).toList();
        List<BookingSeat> seats = bookingSeatRepository.findByBookingFlight_Id(direction.getId());
        java.time.LocalDateTime now = access.now();
        List<CheckinDtos.SegmentView> segmentViews = segments.stream().map(segment -> new CheckinDtos.SegmentView(segment.getId(),
                segment.getFlightNumber(), segment.getOriginAirport().getIataCode(), segment.getDestinationAirport().getIataCode(),
                segment.getDepartureTime(), segment.getArrivalTime(), direction.getCabinClass().name(), CheckinAccess.international(segment),
                passengers.stream().map(p -> seats.stream()
                        .filter(seat -> seat.getFlightSegment() != null && seat.getFlightSegment().getId().equals(segment.getId())
                                && seat.getPassenger().getId().equals(p.getId())
                                && (seat.getStatus() == BookingSeatStatus.ASSIGNED || seat.getHeldUntil().isAfter(now)))
                        .findFirst()
                        .map(seat -> new CheckinDtos.PassengerSeat(p.getId(), seat.getAircraftSeat().getSeatNumber(), seat.getStatus().name()))
                        .orElse(new CheckinDtos.PassengerSeat(p.getId(), null, null))).toList())).toList();

        List<BookingAddon> owned = bookingAddonRepository.findByBookingFlight_Id(direction.getId());
        List<CheckinDtos.AddonOffer> offers = flightAddonPriceRepository.findByFlight_Id(direction.getFlight().getId()).stream()
                .sorted(Comparator.comparing(offer -> offer.getAddon().getName(), String.CASE_INSENSITIVE_ORDER))
                .map(offer -> new CheckinDtos.AddonOffer(offer.getAddon().getId(), offer.getAddon().getName(), offer.getAddon().getAddonType().name(),
                        offer.getAddon().getCode(), offer.getPrice(), offer.getCurrency(), CheckinOrderService.maxQuantity(offer.getAddon()),
                        owned.stream().filter(line -> line.getPassenger() != null && line.getAddon().getId().equals(offer.getAddon().getId()))
                                .collect(Collectors.groupingBy(line -> line.getPassenger().getId(),
                                        Collectors.summingInt(line -> line.getQuantity() == null ? 1 : line.getQuantity())))
                                .entrySet().stream().sorted(Map.Entry.comparingByKey())
                                .map(entry -> new CheckinDtos.Owned(entry.getKey(), entry.getValue())).toList())).toList();

        return new CheckinDtos.Session(checkin.getId(), booking.getId(), booking.getBookingReference(), direction.getId(),
                checkin.getStatus().name(), checkin.getExpiresAt(), documentRequired,
                segments.stream().filter(CheckinAccess::international).map(FlightSegment::getId).toList(),
                access.allowedDocumentTypes(segments), documentRequired ? CheckinAccess.documentValidUntil(segments) : null,
                passengerViews, segmentViews, offers, orderService.cartView(checkin));
    }

    // ---------- passengers (§4.2–§4.3)

    /** D-CI-5: the holder only confirms name and date of birth; the document is stored only for international directions. */
    @Transactional
    public CheckinDtos.PassengerView confirmPassenger(Long checkinId, Long passengerId, CheckinDtos.PassengerRequest request) {
        CheckinAccess.Context context = access.lockForWrite(checkinId);
        CheckinPassenger row = checkinPassengerRepository.findByCheckin_IdAndPassenger_Id(checkinId, passengerId)
                .orElseThrow(() -> new ResourceNotFoundException("Passenger", passengerId));
        boolean documentRequired = CheckinAccess.documentRequired(context.segments());
        if (documentRequired) {
            CheckinDtos.DocumentRequest document = request.document();
            if (document == null) throw rule("DOCUMENT_REQUIRED", "A travel document is required for an international flight");
            String number = document.number().replaceAll("\\s", "").toUpperCase(Locale.ROOT);
            if (!number.matches("[A-Z0-9]{5,20}")) throw rule("INVALID_DOCUMENT_NUMBER", "The document number must have 5 to 20 letters or digits");
            String nationality = country(document.nationality()), issuingCountry = country(document.issuingCountry());
            if (document.type() == DocumentType.NATIONAL_ID && !access.nationalIdAllowed(context.segments())) {
                throw rule("DOCUMENT_TYPE_NOT_ALLOWED", "A national ID card is accepted only when every flight stays inside the EU/EEA or Switzerland");
            }
            LocalDate validUntil = CheckinAccess.documentValidUntil(context.segments());
            if (document.expiryDate().isBefore(validUntil)) {
                throw rule("DOCUMENT_EXPIRED", "The document must be valid until the arrival date " + validUntil);
            }
            row.setDocumentType(document.type());
            row.setDocumentNumber(number);
            row.setNationality(nationality);
            row.setIssuingCountry(issuingCountry);
            row.setDocumentExpiry(document.expiryDate());
        } else {
            row.setDocumentType(null);
            row.setDocumentNumber(null);
            row.setNationality(null);
            row.setIssuingCountry(null);
            row.setDocumentExpiry(null);
        }
        row.setDetailsConfirmedAt(access.now());
        return passengerView(row.getPassenger(), row, documentRequired,
                access.priorityPassengerIds(context.bookingFlight().getId()).contains(passengerId));
    }

    private static String country(String value) {
        String code = value == null ? "" : value.trim().toUpperCase(Locale.ROOT);
        if (!ISO_COUNTRIES.contains(code)) throw rule("INVALID_COUNTRY", "Country codes must be ISO-3166 two-letter codes");
        return code;
    }

    private static CheckinDtos.PassengerView passengerView(Passenger passenger, CheckinPassenger row, boolean documentRequired, boolean priority) {
        boolean confirmed = row != null && row.getDetailsConfirmedAt() != null;
        CheckinDtos.Document document = null;
        if (documentRequired) {
            document = row != null && row.getDocumentNumber() != null
                    ? new CheckinDtos.Document(row.getDocumentType(), row.getDocumentNumber(), row.getNationality(), row.getIssuingCountry(), row.getDocumentExpiry())
                    : new CheckinDtos.Document(DocumentType.PASSPORT, passenger.getPassportNumber(), prefillCountry(passenger.getNationality()), null, null);
        }
        return new CheckinDtos.PassengerView(passenger.getId(), passenger.getFirstName(), passenger.getLastName(), passenger.getDateOfBirth(),
                priority, confirmed, document);
    }

    private static String prefillCountry(String nationality) {
        String code = nationality == null ? "" : nationality.trim().toUpperCase(Locale.ROOT);
        return ISO_COUNTRIES.contains(code) ? code : null;
    }

    // ---------- seat map (§4.4)

    /** The real seat map of a segment, shared by every booking; seats held in this session's cart stay selectable. */
    public CheckinDtos.SeatMap seatMap(Long checkinId, Long segmentId) {
        Checkin checkin = access.find(checkinId);
        BookingFlight direction = checkin.getBookingFlight();
        FlightSegment segment = access.segments(direction).stream().filter(s -> s.getId().equals(segmentId)).findFirst()
                .orElseThrow(() -> new ResourceNotFoundException("Flight segment", segmentId));
        java.time.LocalDateTime now = access.now();
        Set<Long> occupied = new HashSet<>(bookingSeatRepository.findActiveHeldSeatIds(segmentId,
                List.of(BookingStatus.CANCELLED, BookingStatus.EXPIRED), BookingStatus.PENDING, now));
        Set<Long> ownHeld = bookingSeatRepository.findByBookingFlight_IdAndStatus(direction.getId(), BookingSeatStatus.HELD).stream()
                .filter(seat -> seat.getFlightSegment().getId().equals(segmentId) && seat.getHeldUntil().isAfter(now))
                .map(seat -> seat.getAircraftSeat().getId()).collect(Collectors.toSet());
        Aircraft aircraft = segment.getAircraft();
        List<CheckinDtos.Seat> seats = aircraftSeatRepository.findByAircraft_Id(aircraft.getId()).stream()
                .sorted(Comparator.comparingInt(AircraftSeat::getRowNumber).thenComparing(AircraftSeat::getSeatColumn))
                .map(seat -> new CheckinDtos.Seat(seat.getId(), seat.getSeatNumber(), seat.getCabinClass().name(),
                        seat.getSeatType() == null ? null : seat.getSeatType().name(), seat.getSeatCategory().name(), seat.getRowNumber(),
                        seat.getSeatColumn(), SeatPricing.price(seat), SeatPricing.surcharge(seat), SeatPricing.price(seat, true),
                        !occupied.contains(seat.getId()) || ownHeld.contains(seat.getId()), ownHeld.contains(seat.getId()))).toList();
        return new CheckinDtos.SeatMap(segmentId, aircraft.getId(), aircraft.getModel(), aircraft.getAisleAfterColumns(),
                direction.getCabinClass().name(), seats);
    }

    static boolean isPriority(Addon addon) {
        return addon != null && AddonCodes.PRIORITY_BOARDING.equals(addon.getCode());
    }
}
