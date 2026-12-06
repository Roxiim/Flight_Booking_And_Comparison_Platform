package com.flightplatform.backend.service.checkin;

import com.flightplatform.backend.dto.CheckinDtos;
import com.flightplatform.backend.entity.*;
import com.flightplatform.backend.exception.BusinessRuleException;
import com.flightplatform.backend.exception.ResourceNotFoundException;
import com.flightplatform.backend.repository.*;
import com.flightplatform.backend.service.AddonRules;
import com.flightplatform.backend.service.SeatCapacityService;
import com.flightplatform.backend.service.SeatPricing;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

import static com.flightplatform.backend.service.checkin.CheckinAccess.conflict;
import static com.flightplatform.backend.service.checkin.CheckinAccess.rule;

/**
 * §4.4–§4.5: the cart of paid extras of a check-in session and its simulated payment. Prices are computed here only
 * (client prices are never read). Seats in the cart are booking_seats rows in status HELD until the order's
 * holds_expire_at, so every seat map and capacity query sees them, and uk_booking_segment_seat stays the last guard
 * against selling a seat twice.
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class CheckinOrderService {
    private static final List<BookingStatus> INACTIVE = List.of(BookingStatus.CANCELLED, BookingStatus.EXPIRED);

    private final CheckinAccess access;
    private final CheckinOrderRepository orderRepository;
    private final CheckinOrderItemRepository itemRepository;
    private final BookingSeatRepository bookingSeatRepository;
    private final BookingAddonRepository bookingAddonRepository;
    private final AircraftSeatRepository aircraftSeatRepository;
    private final AddonRepository addonRepository;
    private final FlightAddonPriceRepository flightAddonPriceRepository;
    private final PaymentRepository paymentRepository;
    private final SeatCapacityService seatCapacityService;

    // ---------- cart

    /** Replaces the cart of a session (idempotent); an empty request clears it. */
    @Transactional
    public CheckinDtos.Cart replaceCart(Long checkinId, CheckinDtos.CartRequest request) {
        CheckinAccess.Context context = access.lockForWrite(checkinId);
        Checkin checkin = context.checkin();
        BookingFlight direction = context.bookingFlight();
        LocalDateTime now = access.now();
        List<CheckinDtos.SeatItem> seatItems = request.seats() == null ? List.of() : request.seats();
        List<CheckinDtos.AddonItem> addonItems = request.addons() == null ? List.of() : request.addons();

        CheckinOrder order = orderRepository.findFirstByCheckin_IdAndStatus(checkinId, CheckinOrderStatus.DRAFT).orElse(null);
        releaseHeldSeats(direction.getId());
        if (order != null) itemRepository.deleteAllInBatch(itemRepository.findByOrder_IdOrderByIdAsc(order.getId()));
        if (seatItems.isEmpty() && addonItems.isEmpty()) {
            if (order != null) order.setStatus(CheckinOrderStatus.DISCARDED);
            return emptyCart();
        }

        Map<Long, Passenger> passengers = context.passengers().stream().collect(Collectors.toMap(Passenger::getId, Function.identity()));
        Map<Long, FlightSegment> segments = context.segments().stream().collect(Collectors.toMap(FlightSegment::getId, Function.identity()));
        List<BookingAddon> owned = bookingAddonRepository.findByBookingFlight_Id(direction.getId());
        Set<Long> priority = new HashSet<>(access.priorityPassengerIds(direction.getId()));

        // Add-ons first: Priority Boarding in the cart already makes the standard seat free (D-CI-3).
        record AddonLine(Passenger passenger, Addon addon, int quantity, BigDecimal unitPrice) { }
        List<AddonLine> addonLines = new ArrayList<>();
        Set<String> uniqueAddons = new HashSet<>();
        for (CheckinDtos.AddonItem item : addonItems) {
            Passenger passenger = passenger(passengers, item.passengerId());
            Addon addon = addonRepository.findById(item.addonId()).orElseThrow(() -> new ResourceNotFoundException("Add-on", item.addonId()));
            FlightAddonPrice offer = flightAddonPriceRepository.findByFlight_IdAndAddon_Id(direction.getFlight().getId(), addon.getId())
                    .orElseThrow(() -> rule("ADDON_NOT_OFFERED", "This add-on is not offered on this flight"));
            if (!uniqueAddons.add(passenger.getId() + ":" + addon.getId())) throw rule("ADDON_LIMIT", "An add-on is listed twice for one passenger");
            try {
                AddonRules.validateSelection(addon, item.quantity(), true);
            } catch (BusinessRuleException limit) {
                throw rule("ADDON_LIMIT", limit.getMessage());
            }
            int already = owned.stream().filter(line -> line.getPassenger() != null && line.getPassenger().getId().equals(passenger.getId())
                    && line.getAddon().getId().equals(addon.getId())).mapToInt(line -> line.getQuantity() == null ? 1 : line.getQuantity()).sum();
            if (already + item.quantity() > maxQuantity(addon)) {
                throw rule("ADDON_LIMIT", already > 0 && maxQuantity(addon) == 1 ? addon.getName() + " is already booked for this passenger"
                        : "At most " + maxQuantity(addon) + " pieces of " + addon.getName() + " per passenger, including those already booked");
            }
            if (CheckinService.isPriority(addon)) priority.add(passenger.getId());
            addonLines.add(new AddonLine(passenger, addon, item.quantity(), offer.getPrice()));
        }

        record SeatLine(Passenger passenger, FlightSegment segment, AircraftSeat seat, BigDecimal price, boolean priority) { }
        List<SeatLine> seatLines = new ArrayList<>();
        Set<String> uniqueSeats = new HashSet<>(), uniqueAircraftSeats = new HashSet<>();
        for (CheckinDtos.SeatItem item : seatItems) {
            FlightSegment segment = Optional.ofNullable(segments.get(item.segmentId()))
                    .orElseThrow(() -> new ResourceNotFoundException("Flight segment", item.segmentId()));
            Passenger passenger = passenger(passengers, item.passengerId());
            if (!uniqueSeats.add(passenger.getId() + ":" + segment.getId())) {
                throw rule("SEAT_ALREADY_IN_CART", "Each passenger may choose one seat per flight segment");
            }
            AircraftSeat seat = aircraftSeatRepository.findById(item.aircraftSeatId())
                    .orElseThrow(() -> new ResourceNotFoundException("Aircraft seat", item.aircraftSeatId()));
            if (!seat.getAircraft().getId().equals(segment.getAircraft().getId())) {
                throw rule("SEAT_NOT_ON_SEGMENT", "Seat " + seat.getSeatNumber() + " is not on the aircraft of flight " + segment.getFlightNumber());
            }
            if (!uniqueAircraftSeats.add(segment.getId() + ":" + seat.getId())) throw conflict("SEAT_TAKEN", "Seat " + seat.getSeatNumber() + " is chosen twice");
            // D-CI-6: a seat bought with the booking stays.
            if (bookingSeatRepository.existsByBookingFlight_IdAndFlightSegment_IdAndPassenger_Id(direction.getId(), segment.getId(), passenger.getId())) {
                throw rule("SEAT_ALREADY_ASSIGNED", "This passenger already has a seat on flight " + segment.getFlightNumber());
            }
            boolean hasPriority = priority.contains(passenger.getId());
            seatLines.add(new SeatLine(passenger, segment, seat, SeatPricing.price(seat, hasPriority), hasPriority));
        }

        List<FlightSegment> touched = seatLines.stream().map(SeatLine::segment).distinct().toList();
        if (!touched.isEmpty()) bookingSeatRepository.deleteExpiredHolds(touched.stream().map(FlightSegment::getId).toList(), now);
        var before = seatCapacityService.snapshot(context.segments());
        for (FlightSegment segment : touched) {
            Set<Long> occupied = new HashSet<>(bookingSeatRepository.findActiveHeldSeatIds(segment.getId(), INACTIVE, BookingStatus.PENDING, now));
            for (SeatLine line : seatLines) {
                if (line.segment() == segment && occupied.contains(line.seat().getId())) {
                    throw conflict("SEAT_TAKEN", "Seat " + line.seat().getSeatNumber() + " on flight " + segment.getFlightNumber() + " is no longer available");
                }
            }
        }

        if (order == null) {
            order = new CheckinOrder();
            order.setCheckin(checkin);
            order.setStatus(CheckinOrderStatus.DRAFT);
            order.setCreatedAt(now);
        }
        order.setCurrency("EUR");
        order.setHoldsExpireAt(now.plusMinutes(access.properties().seatHoldMinutes()));
        order.setTotalAmount(BigDecimal.ZERO);
        order = orderRepository.save(order);
        BigDecimal total = BigDecimal.ZERO;
        for (AddonLine line : addonLines) {
            CheckinOrderItem item = item(order, line.passenger(), CheckinItemKind.ADDON, line.unitPrice(), line.quantity());
            item.setAddon(line.addon());
            itemRepository.save(item);
            total = total.add(item.getAmount());
        }
        try {
            for (SeatLine line : seatLines) {
                CheckinOrderItem item = item(order, line.passenger(), CheckinItemKind.SEAT, line.price(), 1);
                item.setFlightSegment(line.segment());
                item.setAircraftSeat(line.seat());
                itemRepository.save(item);
                total = total.add(item.getAmount());
                BookingSeat held = new BookingSeat();
                held.setBookingFlight(direction);
                held.setFlight(direction.getFlight());
                held.setFlightSegment(line.segment());
                held.setPassenger(line.passenger());
                held.setAircraftSeat(line.seat());
                held.setSeatPrice(line.price());
                held.setStatus(BookingSeatStatus.HELD);
                held.setHeldUntil(order.getHoldsExpireAt());
                held.setSource(line.priority() && line.price().signum() == 0 ? BookingSeatSource.CHECKIN_PRIORITY : BookingSeatSource.CHECKIN_PAID);
                held.setCheckinOrderItem(item);
                bookingSeatRepository.save(held);
            }
            bookingSeatRepository.flush();
        } catch (DataIntegrityViolationException taken) {
            throw conflict("SEAT_TAKEN", "One of the chosen seats was taken by another traveller");
        }
        if (!touched.isEmpty()) seatCapacityService.requireNoNewOverbooking(context.segments(), before);
        order.setTotalAmount(total);
        return view(order);
    }

    @Transactional
    public void clearCart(Long checkinId) {
        CheckinAccess.Context context = access.lockForWrite(checkinId);
        discardDraft(context.checkin());
    }

    private static Passenger passenger(Map<Long, Passenger> passengers, Long id) {
        Passenger passenger = passengers.get(id);
        if (passenger == null) throw new ResourceNotFoundException("Passenger", id);
        return passenger;
    }

    private static CheckinOrderItem item(CheckinOrder order, Passenger passenger, CheckinItemKind kind, BigDecimal unitPrice, int quantity) {
        CheckinOrderItem item = new CheckinOrderItem();
        item.setOrder(order);
        item.setPassenger(passenger);
        item.setKind(kind);
        item.setQuantity(quantity);
        item.setUnitPrice(unitPrice);
        item.setAmount(unitPrice.multiply(BigDecimal.valueOf(quantity)));
        return item;
    }

    // ---------- payment (§4.5, §8)

    /**
     * One synchronous simulated payment for the whole DRAFT order. A repeated request with the same idempotency key
     * returns the first result; an order that costs nothing is applied without a payment row.
     */
    @Transactional
    public CheckinDtos.PaymentResult pay(Long checkinId, CheckinDtos.PaymentRequest request) {
        CheckinAccess.Context context = access.lock(checkinId);
        CheckinOrder order = orderRepository.findById(request.orderId())
                .filter(row -> row.getCheckin().getId().equals(checkinId))
                .orElseThrow(() -> new ResourceNotFoundException("Check-in order", request.orderId()));
        if (order.getStatus() != CheckinOrderStatus.DRAFT) {
            if (request.idempotencyKey().equals(order.getIdempotencyKey())) return result(order);
            throw conflict("ORDER_NOT_DRAFT", "This order has already been " + order.getStatus().name().toLowerCase(Locale.ROOT));
        }
        access.requireWritable(context);
        LocalDateTime now = access.now();
        if (order.getHoldsExpireAt() == null || !order.getHoldsExpireAt().isAfter(now)) {
            throw conflict("HOLD_EXPIRED", "The seats in this cart are no longer held; build the cart again");
        }
        order.setIdempotencyKey(request.idempotencyKey());
        if (order.getTotalAmount().signum() == 0) {
            apply(order, context.bookingFlight(), now);
            return result(order);
        }
        Payment payment = new Payment();
        payment.setBooking(context.booking());
        payment.setCheckinOrder(order);
        payment.setAmount(order.getTotalAmount());
        payment.setCurrency(order.getCurrency());
        payment.setPaymentMethod(request.paymentMethod());
        payment.setTransactionReference("SIM-CI-" + UUID.randomUUID());
        payment.setPaymentDate(now);
        if (Boolean.TRUE.equals(request.successful())) {
            payment.setStatus(PaymentStatus.COMPLETED);
            apply(order, context.bookingFlight(), now);
        } else {
            payment.setStatus(PaymentStatus.FAILED);
            order.setStatus(CheckinOrderStatus.FAILED);
            releaseHeldSeats(context.bookingFlight().getId());
        }
        paymentRepository.save(payment);
        orderRepository.saveAndFlush(order);
        return result(order);
    }

    /** Paid (or free) order: held seats become the passengers' seats and the add-ons become booking add-ons. */
    void apply(CheckinOrder order, BookingFlight direction, LocalDateTime now) {
        for (BookingSeat seat : bookingSeatRepository.findByBookingFlight_IdAndStatus(direction.getId(), BookingSeatStatus.HELD)) {
            seat.setStatus(BookingSeatStatus.ASSIGNED);
            seat.setHeldUntil(null);
        }
        for (CheckinOrderItem item : itemRepository.findByOrder_IdOrderByIdAsc(order.getId())) {
            if (item.getKind() != CheckinItemKind.ADDON) continue;
            BookingAddon line = new BookingAddon();
            line.setBookingFlight(direction);
            line.setPassenger(item.getPassenger());
            line.setAddon(item.getAddon());
            line.setQuantity(item.getQuantity());
            line.setPriceAtBooking(item.getUnitPrice());
            line.setCheckinOrder(order);
            bookingAddonRepository.save(line);
        }
        order.setStatus(CheckinOrderStatus.PAID);
        order.setPaidAt(now);
    }

    private CheckinDtos.PaymentResult result(CheckinOrder order) {
        Payment payment = paymentRepository.findFirstByCheckinOrder_IdOrderByIdDesc(order.getId()).orElse(null);
        return new CheckinDtos.PaymentResult(order.getId(), order.getStatus().name(), payment == null ? null : payment.getId(),
                payment == null ? null : payment.getStatus().name(), payment == null ? null : payment.getTransactionReference(),
                order.getTotalAmount(), order.getCurrency());
    }

    // ---------- shared

    /** The current DRAFT cart of a session, or an empty cart. */
    public CheckinDtos.Cart cartView(Checkin checkin) {
        return orderRepository.findFirstByCheckin_IdAndStatus(checkin.getId(), CheckinOrderStatus.DRAFT).map(this::view).orElse(emptyCart());
    }

    /** Drops the DRAFT cart of a session and frees its held seats (abandon, explicit clear, cancellation). */
    @Transactional
    public void discardDraft(Checkin checkin) {
        orderRepository.findFirstByCheckin_IdAndStatus(checkin.getId(), CheckinOrderStatus.DRAFT).ifPresent(order -> {
            releaseHeldSeats(checkin.getBookingFlight().getId());
            order.setStatus(CheckinOrderStatus.DISCARDED);
        });
    }

    void releaseHeldSeats(Long bookingFlightId) {
        List<BookingSeat> held = bookingSeatRepository.findByBookingFlight_IdAndStatus(bookingFlightId, BookingSeatStatus.HELD);
        if (held.isEmpty()) return;
        bookingSeatRepository.deleteAll(held);
        bookingSeatRepository.flush();
    }

    CheckinDtos.Cart view(CheckinOrder order) {
        List<CheckinDtos.CartLine> lines = itemRepository.findByOrder_IdOrderByIdAsc(order.getId()).stream().map(item -> new CheckinDtos.CartLine(
                item.getKind().name(), item.getPassenger().getId(),
                item.getFlightSegment() == null ? null : item.getFlightSegment().getId(),
                item.getAircraftSeat() == null ? null : item.getAircraftSeat().getId(),
                item.getAddon() == null ? null : item.getAddon().getId(),
                item.getKind() == CheckinItemKind.SEAT
                        ? "Seat " + item.getAircraftSeat().getSeatNumber() + " · " + item.getFlightSegment().getFlightNumber()
                        : item.getAddon().getName() + (item.getQuantity() > 1 ? " × " + item.getQuantity() : ""),
                item.getQuantity(), item.getUnitPrice(), item.getAmount())).toList();
        return new CheckinDtos.Cart(order.getId(), order.getStatus().name(), lines, order.getTotalAmount(), order.getCurrency(), order.getHoldsExpireAt());
    }

    /** AddonRules: baggage up to three pieces per passenger and direction, everything else once. */
    static int maxQuantity(Addon addon) {
        return addon.getAddonType() == AddonType.BAGGAGE ? AddonRules.MAX_BAGGAGE_QUANTITY : 1;
    }

    static CheckinDtos.Cart emptyCart() {
        return new CheckinDtos.Cart(null, null, List.of(), BigDecimal.ZERO.setScale(2), "EUR", null);
    }
}
