package com.flightplatform.backend.dto;

import com.flightplatform.backend.entity.BookingStatus;
import com.flightplatform.backend.entity.PaymentMethod;
import com.flightplatform.backend.entity.PaymentStatus;
import com.flightplatform.backend.entity.SeatCategory;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

public final class AirlineBookingDtos {
    private AirlineBookingDtos() { }

    public record Statistics(long totalBookings, long confirmedBookings, long cancelledBookings,
                             long pendingBookings, long passengerCount) { }
    public record PageResponse<T>(List<T> content, long totalElements, int totalPages, int page, int size) { }
    public record BookingsResponse(Statistics statistics, PageResponse<BookingSummary> bookings) { }
    public record BookingSummary(Long id, String bookingReference, LocalDateTime createdAt, String customerName,
                                 BookingStatus status, PaymentStatus paymentStatus, Integer passengerCount,
                                 BigDecimal totalAmount, String currency, boolean amountIsBookingWide,
                                 List<FlightLeg> flights) { }
    public record BookingDetails(BookingSummary booking, Customer customer, List<Passenger> passengers,
                                 List<PaymentInfo> payments) { }
    public record Customer(String name, String email) { }
    public record FlightLeg(Long bookingFlightId, Long flightId, String fareName,
                            BigDecimal pricePerPassengerAtBooking, String currency,
                            List<FlightSegment> segments) { }
    public record FlightSegment(Long id, Integer sequenceNumber, String flightNumber, String airlineName,
                                Airport from, Airport to, LocalDateTime departureTime, LocalDateTime arrivalTime,
                                String aircraftModel, long passengerCount, List<Passenger> passengers) { }
    public record Airport(String iataCode, String city, String name) { }
    public record Passenger(Long id, String firstName, String lastName, List<SeatAssignment> seats,
                            boolean personalItemIncluded, String personalItemDimensions,
                            List<AddonSnapshot> addOns) { }
    public record SeatAssignment(Long flightSegmentId, String flightNumber, String seatNumber,
                                 SeatCategory category, BigDecimal priceAtBooking) { }
    public record AddonSnapshot(String name, String type, Integer baggageWeightKg, Integer quantity,
                                BigDecimal unitPriceAtBooking, BigDecimal lineTotalAtBooking) { }
    public record PaymentInfo(PaymentStatus status, PaymentMethod method, BigDecimal amount,
                              String currency, String transactionReference, LocalDateTime paymentDate) { }
    public record PassengerManifest(PageResponse<ManifestPassenger> passengers) { }
    public record ManifestPassenger(String passengerName, String bookingReference, BookingStatus bookingStatus,
                                    Long flightId, Long segmentId, String flightNumber, String fromIata,
                                    String toIata, LocalDateTime departureTime, String seatNumber,
                                    SeatCategory seatCategory, BigDecimal seatPrice,
                                    PaymentStatus paymentStatus, boolean personalItemIncluded,
                                    String personalItemDimensions, List<AddonSnapshot> baggageAndServices,
                                    boolean checkedIn, Integer boardingGroup, Integer boardingSequence) { }
}
