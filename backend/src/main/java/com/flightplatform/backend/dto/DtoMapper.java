package com.flightplatform.backend.dto;

import com.flightplatform.backend.entity.*;
import java.math.BigDecimal;
import java.util.List;
import java.time.Duration;

public final class DtoMapper {
    private DtoMapper() { }

    public static AirlineDtos.Response airline(Airline entity) {
        return new AirlineDtos.Response(entity.getId(), entity.getName(), entity.getCode(), entity.getCountry(),
                entity.getWebsite(), entity.getSupportEmail(), entity.getCreatedAt());
    }

    public static UserDtos.Response user(User entity) {
        return new UserDtos.Response(entity.getId(), entity.getFirstName(), entity.getLastName(), entity.getEmail(),
                entity.getPhoneNumber(), entity.getRole(), entity.getAirline() == null ? null : entity.getAirline().getId(), entity.getActive(),
                entity.getCreatedAt(), entity.getUpdatedAt());
    }

    public static AirportDtos.Response airport(Airport entity) {
        return new AirportDtos.Response(entity.getId(), entity.getName(), entity.getIataCode(), entity.getCity(), entity.getCountry(),
                entity.getTimezone(), entity.getCountryCode());
    }

    public static AircraftDtos.Response aircraft(Aircraft entity) {
        return new AircraftDtos.Response(entity.getId(), entity.getAirline().getId(), entity.getAirline().getName(),
                entity.getModel(), entity.getRegistrationNumber(), entity.getTotalSeats(), entity.getAisleAfterColumns(),
                entity.getStandardSeatPrice());
    }

    public static AircraftSeatDtos.Response aircraftSeat(AircraftSeat entity) {
        return new AircraftSeatDtos.Response(entity.getId(), entity.getAircraft().getId(), entity.getSeatNumber(), entity.getCabinClass(), entity.getSeatType(),
                entity.getRowNumber(), entity.getSeatColumn(), entity.getSeatCategory(), entity.getAdditionalPrice());
    }

    public static FlightFareDtos.Response fare(FlightFare entity) {
        return new FlightFareDtos.Response(entity.getId(), entity.getFlight().getId(), "Base ticket", entity.getPrice(), entity.getCurrency(),
                entity.getPersonalItemIncluded(), entity.getCabinBagIncluded(), entity.getCheckedBagsIncluded(),
                entity.getCheckedBagWeightKg(), entity.getChangesAllowed(), entity.getRefundAllowed(),
                entity.getPersonalItemLengthCm(), entity.getPersonalItemWidthCm(), entity.getPersonalItemHeightCm(), entity.isBaseTicket());
    }

    public static ServiceDtos.Response service(com.flightplatform.backend.entity.Service entity) {
        return new ServiceDtos.Response(entity.getId(), entity.getName(), entity.getDescription());
    }

    public static FlightDtos.SummaryResponse flightSummary(Flight entity) {
        return new FlightDtos.SummaryResponse(entity.getId(), entity.getAirline().getId(), entity.getAirline().getName(),
                entity.getAircraft().getId(), entity.getAircraft().getModel(), entity.getFlightNumber(), airportSummary(entity.getOriginAirport()),
                airportSummary(entity.getDestinationAirport()), entity.getDepartureTime(), entity.getArrivalTime(), entity.getNumberOfStops(),
                entity.getStatus(), entity.isItineraryComplete(), durationMinutes(entity), segmentResponses(entity),
                entity.getFares().stream().map(DtoMapper::fare).toList(), entity.getSchedule() != null);
    }

    public static FlightDtos.DetailsResponse flightDetails(Flight entity) {
        return new FlightDtos.DetailsResponse(entity.getId(), entity.getAirline().getId(), entity.getAirline().getName(),
                entity.getAircraft().getId(), entity.getAircraft().getModel(), entity.getFlightNumber(), airportSummary(entity.getOriginAirport()),
                airportSummary(entity.getDestinationAirport()), entity.getDepartureTime(), entity.getArrivalTime(), entity.getNumberOfStops(),
                entity.getStatus(), entity.isItineraryComplete(), durationMinutes(entity), segmentResponses(entity),
                entity.getFares().stream().map(DtoMapper::fare).toList(),
                entity.getFlightServices().stream().map(FlightService::getService).map(DtoMapper::service).toList(),
                entity.getSchedule() != null);
    }

    public static PassengerDtos.Response passenger(Passenger entity) {
        return new PassengerDtos.Response(entity.getId(), entity.getBooking().getId(), entity.getFirstName(), entity.getLastName(),
                entity.getDateOfBirth(), maskDocumentNumber(entity.getPassportNumber()), entity.getNationality());
    }

    /** Check-in phase 1 (D-CI-9): a document number is never returned in full; only its last four characters. */
    public static String maskDocumentNumber(String number) {
        if (number == null || number.isBlank()) return null;
        String trimmed = number.trim();
        return trimmed.length() <= 4 ? "••••" : "•••• " + trimmed.substring(trimmed.length() - 4);
    }

    public static BookingSeatDtos.Response bookingSeat(BookingSeat entity) {
        return new BookingSeatDtos.Response(entity.getId(), entity.getBookingFlight().getId(), entity.getFlight().getId(),
                entity.getFlightSegment() == null ? null : entity.getFlightSegment().getId(),
                entity.getFlightSegment() == null ? null : entity.getFlightSegment().getSequenceNumber(),
                entity.getPassenger().getId(), entity.getPassenger().getFirstName() + " " + entity.getPassenger().getLastName(),
                entity.getAircraftSeat().getId(), entity.getAircraftSeat().getSeatNumber(), entity.getSeatPrice(),
                entity.getAircraftSeat().getSeatType(), entity.getAircraftSeat().getSeatCategory());
    }

    public static AddonDtos.Response addon(Addon entity) {
        return new AddonDtos.Response(entity.getId(), entity.getName(), entity.getDescription(), entity.getPrice(),
                entity.getCurrency(), entity.getAddonType(), entity.getBaggageWeightKg(), entity.getCode(), entity.getCode() != null);
    }

    public static BookingAddonDtos.Response bookingAddon(BookingAddon entity) {
        BigDecimal lineTotal = entity.getPriceAtBooking().multiply(BigDecimal.valueOf(entity.getQuantity()));
        return new BookingAddonDtos.Response(entity.getId(), entity.getBookingFlight().getId(),
                entity.getPassenger() == null ? null : entity.getPassenger().getId(), entity.getAddon().getId(),
                entity.getAddon().getName(), entity.getQuantity(), entity.getPriceAtBooking(), lineTotal);
    }

    public static BookingDtos.SummaryResponse booking(Booking entity) {
        return booking(entity, null, null, null);
    }

    public static BookingDtos.SummaryResponse booking(Booking entity, Boolean cancellable, String cancellationBlockedReason) {
        return booking(entity, cancellable, cancellationBlockedReason, null);
    }

    public static BookingDtos.SummaryResponse booking(Booking entity, Boolean cancellable, String cancellationBlockedReason,
                                                      BookingDtos.RouteSummary route) {
        return booking(entity, cancellable, cancellationBlockedReason, route, null);
    }

    public static BookingDtos.SummaryResponse booking(Booking entity, Boolean cancellable, String cancellationBlockedReason,
                                                      BookingDtos.RouteSummary route, List<CheckinDtos.DirectionSummary> checkin) {
        return new BookingDtos.SummaryResponse(entity.getId(), entity.getUser().getId(), entity.getBookingReference(), entity.getStatus(),
                entity.getTotalPrice(), entity.getCurrency(), entity.getCreatedAt(), entity.getExpiresAt(),
                cancellable, cancellationBlockedReason,
                route == null ? null : route.originIataCode(), route == null ? null : route.destinationIataCode(),
                route == null ? null : route.firstDepartureTime(), route == null ? null : route.roundTrip(),
                route == null ? null : route.cancelledByAirline(), checkin);
    }

    public static BookingDtos.FlightSegmentResponse bookingFlight(BookingFlight entity) {
        List<BookingSeatDtos.Response> seats = entity.getSeats().stream()
                .filter(seat -> seat.getStatus() != BookingSeatStatus.HELD).map(DtoMapper::bookingSeat).toList();
        List<BookingAddonDtos.Response> addons = entity.getAddons().stream().map(DtoMapper::bookingAddon).toList();
        Flight flight = entity.getFlight();
        return new BookingDtos.FlightSegmentResponse(entity.getId(), flight.getId(), flight.getFlightNumber(),
                flight.getOriginAirport().getIataCode(), flight.getDestinationAirport().getIataCode(),
                flight.getDepartureTime(), flight.getArrivalTime(), entity.getFare().getId(), entity.getFare().getFareName(),
                entity.getPriceAtBooking(), entity.getFare().getPersonalItemIncluded(), entity.getFare().getPersonalItemLengthCm(),
                entity.getFare().getPersonalItemWidthCm(), entity.getFare().getPersonalItemHeightCm(),
                entity.getFare().getCheckedBagsIncluded(), segmentResponses(flight), seats, addons);
    }

    public static PaymentDtos.Response payment(Payment entity) {
        return new PaymentDtos.Response(entity.getId(), entity.getBooking().getId(), entity.getAmount(), entity.getCurrency(),
                entity.getPaymentMethod(), entity.getStatus(), entity.getTransactionReference(), entity.getPaymentDate());
    }

    public static FlightDtos.AirportSummary airportSummary(Airport airport) {
        return new FlightDtos.AirportSummary(airport.getId(), airport.getName(), airport.getIataCode(), airport.getCity(), airport.getCountry());
    }

    private static long durationMinutes(Flight flight) {
        return Duration.between(flight.getDepartureTime(), flight.getArrivalTime()).toMinutes();
    }

    private static List<FlightDtos.SegmentResponse> segmentResponses(Flight flight) {
        List<FlightSegment> segments = flight.getSegments();
        return java.util.stream.IntStream.range(0, segments.size()).mapToObj(index -> {
            FlightSegment segment = segments.get(index);
            Long layover = index + 1 < segments.size()
                    ? Duration.between(segment.getArrivalTime(), segments.get(index + 1).getDepartureTime()).toMinutes()
                    : null;
            return new FlightDtos.SegmentResponse(segment.getId(), segment.getSequenceNumber(),
                    segment.getAirline().getId(), segment.getAirline().getName(),
                    segment.getAircraft().getId(), segment.getAircraft().getModel(), segment.getFlightNumber(),
                    airportSummary(segment.getOriginAirport()), airportSummary(segment.getDestinationAirport()),
                    segment.getDepartureTime(), segment.getArrivalTime(),
                    Duration.between(segment.getDepartureTime(), segment.getArrivalTime()).toMinutes(), layover);
        }).toList();
    }
}
