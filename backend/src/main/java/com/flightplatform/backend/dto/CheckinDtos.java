package com.flightplatform.backend.dto;

import com.flightplatform.backend.entity.DocumentType;
import com.flightplatform.backend.entity.PaymentMethod;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

/** Online check-in API (docs/features/checkin-design.md §7). Error messages start with a reason code in brackets. */
public final class CheckinDtos {
    private CheckinDtos() { }

    /** One direction of a booking: its window (instants and local time at the departure airport) and its session. */
    public record DirectionStatus(Long bookingFlightId, String direction, Long flightId, String origin, String destination,
                                  LocalDateTime departureLocal, Instant opensAt, Instant closesAt,
                                  LocalDateTime opensAtLocal, LocalDateTime closesAtLocal, boolean priorityWindow,
                                  String status, String blockedReason, Long checkinId) { }

    /** Phase 3 step 0: the check-in of one direction as shown on the customer's booking list and details (same rules as DirectionStatus). */
    public record DirectionSummary(Long bookingFlightId, String direction, Long checkinId, String origin, String destination,
                                   LocalDateTime departureLocal, String status, Instant opensAt, Instant closesAt,
                                   LocalDateTime opensAtLocal, LocalDateTime closesAtLocal, boolean priorityWindow,
                                   String blockedReason) { }

    public record StartRequest(@NotNull Long bookingFlightId) { }

    public record Session(Long id, Long bookingId, String bookingReference, Long bookingFlightId, String status,
                          LocalDateTime expiresAt, boolean documentRequired, List<Long> internationalSegmentIds,
                          List<String> allowedDocumentTypes, LocalDate documentValidUntil,
                          List<PassengerView> passengers, List<SegmentView> segments, List<AddonOffer> addonOffers, Cart cart) { }

    /** {@code document} is the full document (prefilled from the booking until confirmed); it is never returned elsewhere. */
    public record PassengerView(Long id, String firstName, String lastName, LocalDate dateOfBirth, boolean priority,
                                boolean confirmed, Document document) { }

    public record Document(DocumentType type, String number, String nationality, String issuingCountry, LocalDate expiryDate) { }

    public record SegmentView(Long id, String flightNumber, String origin, String destination, LocalDateTime departureLocal,
                              LocalDateTime arrivalLocal, String cabinClass, boolean international, List<PassengerSeat> seats) { }

    /** {@code status}: ASSIGNED (paid or free seat), HELD (in the cart) or null (a free seat is assigned at completion). */
    public record PassengerSeat(Long passengerId, String seatNumber, String status) { }

    public record AddonOffer(Long addonId, String name, String type, String code, BigDecimal price, String currency,
                             int maxQuantity, List<Owned> alreadyOwned) { }

    public record Owned(Long passengerId, int quantity) { }

    public record PassengerRequest(@NotNull @AssertTrue(message = "The passenger details must be confirmed") Boolean confirmed,
                                   @Valid DocumentRequest document) { }

    public record DocumentRequest(@NotNull DocumentType type, @NotBlank @Size(max = 30) String number,
                                  @NotBlank @Size(max = 2) String nationality, @NotBlank @Size(max = 2) String issuingCountry,
                                  @NotNull LocalDate expiryDate) { }

    public record SeatMap(Long segmentId, Long aircraftId, String aircraftModel, String aisleAfterColumns, String cabinClass,
                          List<Seat> seats) { }

    /** price = standard + surcharge; priorityPrice = surcharge only (what a passenger with Priority Boarding pays). */
    public record Seat(Long aircraftSeatId, String seatNumber, String cabinClass, String seatType, String category,
                       int rowNumber, String seatColumn, BigDecimal price, BigDecimal surcharge, BigDecimal priorityPrice,
                       boolean available, boolean heldByThisCheckin) { }

    public record CartRequest(List<@Valid SeatItem> seats, List<@Valid AddonItem> addons) { }

    public record SeatItem(@NotNull Long passengerId, @NotNull Long segmentId, @NotNull Long aircraftSeatId) { }

    public record AddonItem(@NotNull Long passengerId, @NotNull Long addonId, @NotNull @Positive Integer quantity) { }

    public record Cart(Long orderId, String status, List<CartLine> lines, BigDecimal total, String currency, LocalDateTime holdsExpireAt) { }

    public record CartLine(String kind, Long passengerId, Long segmentId, Long aircraftSeatId, Long addonId, String label,
                           int quantity, BigDecimal unitPrice, BigDecimal amount) { }

    public record PaymentRequest(@NotNull Long orderId, @NotNull PaymentMethod paymentMethod, @NotNull Boolean successful,
                                 @NotBlank @Size(max = 64) String idempotencyKey) { }

    public record PaymentResult(Long orderId, String orderStatus, Long paymentId, String paymentStatus,
                                String transactionReference, BigDecimal amount, String currency) { }

    public record CompleteRequest(Boolean dangerousGoodsDeclared, Boolean termsAccepted, Boolean noRefundAcknowledged) { }

    public record Completed(Long checkinId, String status, List<BoardingPassView> boardingPasses) { }

    /** Boarding time and departure are local times at the departure airport. */
    public record BoardingPassView(Long id, String bookingReference, Long passengerId, String passengerName, Long segmentId,
                                   String flightNumber, String origin, String destination, LocalDate date,
                                   LocalDateTime departureLocal, String seat, LocalDateTime boardingTime, String gate,
                                   int group, int sequence, String status, String qrPngDataUri) {
        /** §19 (4.6): the same pass for the platform admin, without the QR code (and so without its signed token). */
        public AdminBoardingPassView withoutQr() {
            return new AdminBoardingPassView(id, bookingReference, passengerId, passengerName, segmentId, flightNumber, origin,
                    destination, date, departureLocal, seat, boardingTime, gate, group, sequence, status);
        }
    }

    /** §19 (4.6): read-only boarding pass for the platform admin: no QR field and no validation token. */
    public record AdminBoardingPassView(Long id, String bookingReference, Long passengerId, String passengerName, Long segmentId,
                                        String flightNumber, String origin, String destination, LocalDate date,
                                        LocalDateTime departureLocal, String seat, LocalDateTime boardingTime, String gate,
                                        int group, int sequence, String status) { }
}
