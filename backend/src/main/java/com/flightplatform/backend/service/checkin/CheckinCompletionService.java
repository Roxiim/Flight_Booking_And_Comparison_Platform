package com.flightplatform.backend.service.checkin;

import com.flightplatform.backend.dto.CheckinDtos;
import com.flightplatform.backend.entity.*;
import com.flightplatform.backend.repository.*;
import com.flightplatform.backend.service.AirportTime;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

import static com.flightplatform.backend.service.checkin.CheckinAccess.conflict;
import static com.flightplatform.backend.service.checkin.CheckinAccess.rule;

/**
 * §4.6: finishes the check-in of a direction in one transaction under the flight lock: declarations, confirmed
 * passengers and documents, a free order applied, free seats for passengers without one (D-CI-7) and one persisted
 * boarding pass per passenger and segment with the next boarding sequence number (D-CI-1, D-CI-12).
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class CheckinCompletionService {
    private static final List<BookingStatus> INACTIVE = List.of(BookingStatus.CANCELLED, BookingStatus.EXPIRED);

    private final CheckinAccess access;
    private final CheckinOrderService orderService;
    private final BoardingPassService boardingPassService;
    private final CheckinPassengerRepository checkinPassengerRepository;
    private final CheckinOrderRepository orderRepository;
    private final BookingSeatRepository bookingSeatRepository;
    private final AircraftSeatRepository aircraftSeatRepository;
    private final BoardingPassRepository boardingPassRepository;

    @Transactional
    public CheckinDtos.Completed complete(Long checkinId, CheckinDtos.CompleteRequest request) {
        CheckinAccess.Context context = access.lockForWrite(checkinId);
        if (request == null || !Boolean.TRUE.equals(request.dangerousGoodsDeclared()) || !Boolean.TRUE.equals(request.termsAccepted())
                || !Boolean.TRUE.equals(request.noRefundAcknowledged())) {
            throw rule("DECLARATIONS_REQUIRED", "Confirm the dangerous goods declaration, the terms and that the booking can no longer be refunded");
        }
        LocalDateTime now = access.now();
        Checkin checkin = context.checkin();
        BookingFlight direction = context.bookingFlight();
        requirePassengersReady(checkinId, context);

        CheckinOrder draft = orderRepository.findFirstByCheckin_IdAndStatus(checkinId, CheckinOrderStatus.DRAFT).orElse(null);
        if (draft != null) {
            if (draft.getTotalAmount().signum() > 0) throw conflict("UNPAID_EXTRAS", "Pay for the extras in the cart or empty the cart first");
            if (draft.getHoldsExpireAt() == null || !draft.getHoldsExpireAt().isAfter(now)) {
                throw conflict("HOLD_EXPIRED", "The seats in the cart are no longer held; choose them again");
            }
            orderService.apply(draft, direction, now);
            bookingSeatRepository.flush();
        }

        Map<Long, Map<Long, BookingSeat>> seats = assignMissingSeats(context, now);
        Set<Long> priority = access.priorityPassengerIds(direction.getId());
        List<BoardingPass> passes = new ArrayList<>();
        for (FlightSegment segment : context.segments()) {
            int sequence = boardingPassRepository.maxSequence(segment.getId());
            LocalDateTime boarding = AirportTime.atAirport(AirportTime.toInstant(segment.getDepartureTime(), segment.getOriginAirport())
                    .minus(Duration.ofMinutes(access.properties().boardingMinutesBeforeDeparture())), segment.getOriginAirport());
            for (Passenger passenger : context.passengers()) {
                BookingSeat seat = seats.get(segment.getId()).get(passenger.getId());
                BoardingPass pass = new BoardingPass();
                pass.setCheckin(checkin);
                pass.setPassenger(passenger);
                pass.setFlightSegment(segment);
                pass.setBookingSeat(seat);
                pass.setSeatNumber(seat.getAircraftSeat().getSeatNumber());
                pass.setBoardingGroup(priority.contains(passenger.getId()) ? 1 : 2);
                pass.setSequenceNumber(++sequence);
                pass.setBoardingTime(boarding);
                pass.setStatus(BoardingPassStatus.VALID);
                pass.setToken(UUID.randomUUID().toString().replace("-", ""));
                pass.setIssuedAt(now);
                passes.add(boardingPassRepository.save(pass));
            }
        }
        checkin.setStatus(CheckinStatus.COMPLETED);
        checkin.setCompletedAt(now);
        checkin.setDangerousGoodsDeclaredAt(now);
        checkin.setTermsAcceptedAt(now);
        checkin.setNoRefundAcknowledgedAt(now);
        boardingPassRepository.flush();
        return new CheckinDtos.Completed(checkin.getId(), checkin.getStatus().name(), boardingPassService.views(passes));
    }

    private void requirePassengersReady(Long checkinId, CheckinAccess.Context context) {
        Map<Long, CheckinPassenger> rows = checkinPassengerRepository.findByCheckin_Id(checkinId).stream()
                .collect(Collectors.toMap(row -> row.getPassenger().getId(), Function.identity()));
        boolean documentRequired = CheckinAccess.documentRequired(context.segments());
        LocalDate validUntil = CheckinAccess.documentValidUntil(context.segments());
        for (Passenger passenger : context.passengers()) {
            CheckinPassenger row = rows.get(passenger.getId());
            if (row == null || row.getDetailsConfirmedAt() == null) {
                throw rule("PASSENGERS_NOT_CONFIRMED", "Confirm the details of every passenger first");
            }
            if (documentRequired && row.getDocumentNumber() == null) throw rule("DOCUMENT_REQUIRED", "Every passenger needs a travel document");
            if (documentRequired && row.getDocumentExpiry().isBefore(validUntil)) {
                throw rule("DOCUMENT_EXPIRED", "A travel document must be valid until the arrival date " + validUntil);
            }
        }
    }

    /** Seat per segment and passenger: the ones they have, plus free seats for the others (standard, together; D-CI-7). */
    private Map<Long, Map<Long, BookingSeat>> assignMissingSeats(CheckinAccess.Context context, LocalDateTime now) {
        BookingFlight direction = context.bookingFlight();
        Map<Long, Map<Long, BookingSeat>> result = new HashMap<>();
        for (FlightSegment segment : context.segments()) {
            Map<Long, BookingSeat> bySegment = new HashMap<>();
            bookingSeatRepository.findByBookingFlight_Id(direction.getId()).stream()
                    .filter(seat -> seat.getStatus() == BookingSeatStatus.ASSIGNED && seat.getFlightSegment() != null
                            && seat.getFlightSegment().getId().equals(segment.getId()))
                    .forEach(seat -> bySegment.put(seat.getPassenger().getId(), seat));
            List<Passenger> missing = context.passengers().stream().filter(p -> !bySegment.containsKey(p.getId())).toList();
            if (!missing.isEmpty()) {
                bookingSeatRepository.deleteExpiredHolds(List.of(segment.getId()), now);
                Set<Long> occupied = new HashSet<>(bookingSeatRepository.findActiveHeldSeatIds(segment.getId(), INACTIVE, BookingStatus.PENDING, now));
                Aircraft aircraft = segment.getAircraft();
                List<AircraftSeat> all = aircraftSeatRepository.findByAircraft_Id(aircraft.getId());
                Map<Long, AircraftSeat> byId = all.stream().collect(Collectors.toMap(AircraftSeat::getId, Function.identity()));
                List<String> columns = all.stream().map(AircraftSeat::getSeatColumn).distinct().sorted().toList();
                Set<String> aisles = Arrays.stream(Optional.ofNullable(aircraft.getAisleAfterColumns()).orElse("C").split(","))
                        .map(String::trim).collect(Collectors.toSet());
                List<SeatAutoAssigner.Candidate> free = all.stream()
                        .filter(seat -> seat.getCabinClass() == direction.getCabinClass() && !occupied.contains(seat.getId()))
                        .map(seat -> new SeatAutoAssigner.Candidate(seat.getId(), seat.getRowNumber(), seat.getSeatColumn(),
                                seat.getSeatCategory() == SeatCategory.STANDARD, seat.getAdditionalPrice()))
                        .toList();
                List<SeatAutoAssigner.Candidate> chosen = SeatAutoAssigner.assign(free, missing.size(), columns, aisles);
                if (chosen.size() < missing.size()) {
                    throw conflict("NO_SEAT_AVAILABLE", "No free seat is left in the cabin on flight " + segment.getFlightNumber() + "; try again shortly");
                }
                for (int index = 0; index < missing.size(); index++) {
                    BookingSeat seat = new BookingSeat();
                    seat.setBookingFlight(direction);
                    seat.setFlight(direction.getFlight());
                    seat.setFlightSegment(segment);
                    seat.setPassenger(missing.get(index));
                    seat.setAircraftSeat(byId.get(chosen.get(index).seatId()));
                    seat.setSeatPrice(BigDecimal.ZERO.setScale(2));
                    seat.setStatus(BookingSeatStatus.ASSIGNED);
                    seat.setSource(BookingSeatSource.CHECKIN_AUTO);
                    bySegment.put(missing.get(index).getId(), bookingSeatRepository.save(seat));
                }
            }
            result.put(segment.getId(), bySegment);
        }
        bookingSeatRepository.flush();
        return result;
    }
}
