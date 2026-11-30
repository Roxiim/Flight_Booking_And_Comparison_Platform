package com.flightplatform.backend.service;

import com.flightplatform.backend.dto.BookingDtos;
import com.flightplatform.backend.entity.*;
import com.google.zxing.BarcodeFormat;
import com.google.zxing.client.j2se.MatrixToImageWriter;
import com.google.zxing.qrcode.QRCodeWriter;
import org.springframework.stereotype.Service;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Base64;
import java.util.HexFormat;
import java.util.ArrayList;
import java.util.List;

/** Deterministically renders minimal demo tickets for paid, confirmed bookings. */
@Service
public class TicketQrService {
    public List<BookingDtos.TicketResponse> tickets(Booking booking, List<Passenger> passengers,
                                                    List<BookingFlight> bookingFlights) {
        if (booking.getStatus() == BookingStatus.PENDING) return List.of();
        boolean valid = booking.getStatus() == BookingStatus.CONFIRMED;
        List<BookingDtos.TicketResponse> result = new ArrayList<>();
        for (BookingFlight bookingFlight : bookingFlights) {
            for (FlightSegment segment : bookingFlight.getFlight().getSegments()) {
                for (Passenger passenger : passengers) {
                    String ticketId = ticketId(booking.getBookingReference(), passenger.getId(), segment.getId());
                    String payload = "{\"bookingReference\":\"" + booking.getBookingReference()
                            + "\",\"ticketId\":\"" + ticketId + "\",\"passengerReference\":\"P"
                            + passenger.getId() + "\",\"flightSegmentReference\":\"S" + segment.getId()
                            + "\",\"status\":\"" + (valid ? "VALID" : "VOID") + "\"}";
                    result.add(new BookingDtos.TicketResponse(ticketId, passenger.getId(),
                            passenger.getFirstName() + " " + passenger.getLastName(), segment.getId(),
                            segment.getFlightNumber(), valid ? "VALID" : "VOID", valid ? pngDataUri(payload) : null));
                }
            }
        }
        return List.copyOf(result);
    }

    private static String ticketId(String bookingReference, Long passengerId, Long segmentId) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(
                    (bookingReference + ":" + passengerId + ":" + segmentId).getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest, 0, 12).toUpperCase();
        } catch (Exception e) {
            throw new IllegalStateException("Could not create ticket identifier", e);
        }
    }

    private static String pngDataUri(String payload) {
        try (ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            var matrix = new QRCodeWriter().encode(payload, BarcodeFormat.QR_CODE, 280, 280);
            MatrixToImageWriter.writeToStream(matrix, "PNG", output);
            return "data:image/png;base64," + Base64.getEncoder().encodeToString(output.toByteArray());
        } catch (Exception e) {
            throw new IllegalStateException("Could not render demo ticket QR code", e);
        }
    }
}
