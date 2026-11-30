package com.flightplatform.backend.dto;

import com.flightplatform.backend.entity.BookingStatus;
import com.flightplatform.backend.entity.FlightStatus;
import com.flightplatform.backend.entity.PaymentMethod;
import com.flightplatform.backend.entity.PaymentStatus;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

public final class PlatformAdminDtos {
    private PlatformAdminDtos() { }

    public record Revenue(String currency, BigDecimal amount) { }
    public record Dashboard(long users, long airlines, long flights, long upcomingFlights,
                            long bookings, long passengers, List<Revenue> completedRevenue,
                            List<BookingSummary> recentBookings) { }
    public record BookingSummary(Long id, String bookingReference, BookingStatus status,
                                 BigDecimal totalPrice, String currency, LocalDateTime createdAt,
                                 String customerName, String customerEmail, int passengerCount,
                                 List<PaymentStatus> paymentStatuses) { }
    public record BookingDetails(BookingSummary booking, List<String> passengerNames,
                                 List<BookingFlightSummary> flights, List<PaymentSummary> payments) { }
    public record BookingFlightSummary(Long id, String flightNumber, String route,
                                       LocalDateTime departureTime, LocalDateTime arrivalTime,
                                       String airline, String fareName, BigDecimal priceAtBooking) { }
    public record PaymentSummary(Long id, BigDecimal amount, String currency, PaymentMethod method,
                                 PaymentStatus status, LocalDateTime paymentDate) { }
    public record FlightList(PageResponse<FlightDtos.SummaryResponse> flights) { }
}
