package com.flightplatform.backend.dto;

import com.flightplatform.backend.entity.BookingStatus;
import com.flightplatform.backend.dto.PassengerDtos.Request;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Positive;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

public final class BookingDtos {
    private BookingDtos() { }
    public record CreateRequest(@NotEmpty @Size(max = 9) List<@NotNull @Valid Request> passengers,
                                @NotEmpty @Size(max = 2) List<@NotNull @Valid ItinerarySelection> itineraries) { }
    public record ItinerarySelection(@NotNull Long flightId, @NotNull Long fareId,
                                     /* optional seats (check-in phase 1): may be empty or list only some segments */
                                     List<@NotNull @Valid SegmentSelection> segments,
                                     List<@NotNull @Valid AddonSelection> addons) { }
    public record SegmentSelection(@NotNull Long segmentId,
                                   List<@NotNull @Valid SeatSelection> seats) { }
    public record SeatSelection(@NotNull @Min(0) Integer passengerIndex, @NotNull Long aircraftSeatId) { }
    public record AddonSelection(@NotNull Long addonId, @Min(0) Integer passengerIndex,
                                 @NotNull @Positive Integer quantity) { }
    public record SummaryResponse(Long id, Long userId, String bookingReference, BookingStatus status,
                                  BigDecimal totalPrice, String currency,
                                  LocalDateTime createdAt, LocalDateTime expiresAt,
                                  Boolean cancellable, String cancellationBlockedReason,
                                  String originIataCode, String destinationIataCode, LocalDateTime firstDepartureTime,
                                  Boolean roundTrip, Boolean cancelledByAirline,
                                  /* check-in phase 3: one entry per direction (null where not computed) */
                                  List<CheckinDtos.DirectionSummary> checkin) { }
    /** Route facts shown on the customer's trip cards (C-11/C-12). */
    public record RouteSummary(String originIataCode, String destinationIataCode, LocalDateTime firstDepartureTime,
                               boolean roundTrip, boolean cancelledByAirline) { }
    /** C-09: server-side price breakdown of a booking request, computed with the booking rules but not persisted. */
    public record QuoteLine(String kind, String label, Long flightId, Integer passengerIndex, BigDecimal amount) { }
    public record QuoteResponse(String currency, List<QuoteLine> lines, BigDecimal total) { }
    public record FlightSegmentResponse(Long bookingFlightId, Long flightId, String flightNumber,
                                        String originIataCode, String destinationIataCode,
                                        LocalDateTime departureTime, LocalDateTime arrivalTime,
                                        Long fareId, String fareName, BigDecimal priceAtBooking,
                                        Boolean personalItemIncluded, Integer personalItemLengthCm,
                                        Integer personalItemWidthCm, Integer personalItemHeightCm,
                                        Integer checkedBagsIncluded,
                                        List<FlightDtos.SegmentResponse> segments,
                                        List<BookingSeatDtos.Response> seats,
                                        List<BookingAddonDtos.Response> addons) { }
    public record DetailsResponse(SummaryResponse booking,
                                  List<PassengerDtos.Response> passengers,
                                  List<FlightSegmentResponse> flights,
                                  List<PaymentDtos.Response> payments,
                                  List<TicketResponse> tickets) { }
    public record TicketResponse(String ticketId, Long passengerId, String passengerName,
                                 Long flightSegmentId, String flightNumber, String status,
                                 String qrImageDataUri) { }
}
