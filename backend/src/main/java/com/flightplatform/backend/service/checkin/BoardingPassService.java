package com.flightplatform.backend.service.checkin;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.flightplatform.backend.dto.CheckinDtos;
import com.flightplatform.backend.entity.BoardingPass;
import com.flightplatform.backend.entity.BoardingPassStatus;
import com.flightplatform.backend.entity.FlightSegment;
import com.flightplatform.backend.entity.Passenger;
import com.flightplatform.backend.repository.BoardingPassRepository;
import com.google.zxing.BarcodeFormat;
import com.google.zxing.client.j2se.MatrixToImageWriter;
import com.google.zxing.qrcode.QRCodeWriter;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;

/**
 * §3.7: views of the persisted boarding passes with a signed QR code. The payload holds no document number and no
 * date of birth; its HMAC-SHA256 key is derived from the JWT secret, so no new environment variable is needed.
 */
@Service
@Transactional(readOnly = true)
public class BoardingPassService {
    private final BoardingPassRepository boardingPassRepository;
    private final byte[] signingKey;
    private final ObjectMapper json = new ObjectMapper();

    public BoardingPassService(BoardingPassRepository boardingPassRepository, @Value("${security.jwt.secret-base64}") String jwtSecretBase64) {
        this.boardingPassRepository = boardingPassRepository;
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            digest.update("wayfarer-boarding-pass-v1:".getBytes(StandardCharsets.UTF_8));
            this.signingKey = digest.digest(Base64.getDecoder().decode(jwtSecretBase64));
        } catch (Exception e) {
            throw new IllegalStateException("Could not derive the boarding pass signing key", e);
        }
    }

    public List<CheckinDtos.BoardingPassView> forCheckin(Long checkinId) {
        return views(boardingPassRepository.findByCheckin_IdOrderByFlightSegment_SequenceNumberAscPassenger_IdAsc(checkinId));
    }

    public List<CheckinDtos.BoardingPassView> views(List<BoardingPass> passes) {
        return passes.stream().map(pass -> view(pass, true)).toList();
    }

    /** §19 (4.6): the platform admin's read-only view: the QR code is neither generated nor returned. */
    public List<CheckinDtos.AdminBoardingPassView> forCheckinWithoutQr(Long checkinId) {
        return boardingPassRepository.findByCheckin_IdOrderByFlightSegment_SequenceNumberAscPassenger_IdAsc(checkinId).stream()
                .map(pass -> view(pass, false).withoutQr()).toList();
    }

    /** D-CI-8: the gate set by the airline, otherwise a deterministic simulated gate. */
    public static String gate(FlightSegment segment) {
        return segment.getGate() != null && !segment.getGate().isBlank() ? segment.getGate() : "G" + (segment.getId() % 30 + 1);
    }

    private CheckinDtos.BoardingPassView view(BoardingPass pass, boolean withQr) {
        FlightSegment segment = pass.getFlightSegment();
        Passenger passenger = pass.getPassenger();
        boolean valid = pass.getStatus() == BoardingPassStatus.VALID;
        return new CheckinDtos.BoardingPassView(pass.getId(), pass.getCheckin().getBooking().getBookingReference(), passenger.getId(),
                passenger.getFirstName() + " " + passenger.getLastName(), segment.getId(), segment.getFlightNumber(),
                segment.getOriginAirport().getIataCode(), segment.getDestinationAirport().getIataCode(), segment.getDepartureTime().toLocalDate(),
                segment.getDepartureTime(), pass.getSeatNumber(), pass.getBoardingTime(), gate(segment), pass.getBoardingGroup(),
                pass.getSequenceNumber(), pass.getStatus().name(), valid && withQr ? png(payload(pass)) : null);
    }

    /** The signed QR content: {bp, pnr, passenger, segment, date, seat, group, seq, status, sig}. */
    public String payload(BoardingPass pass) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("bp", pass.getToken());
        body.put("pnr", pass.getCheckin().getBooking().getBookingReference());
        body.put("passenger", pass.getPassenger().getFirstName() + " " + pass.getPassenger().getLastName());
        body.put("segment", pass.getFlightSegment().getFlightNumber());
        body.put("date", pass.getFlightSegment().getDepartureTime().toLocalDate().toString());
        body.put("seat", pass.getSeatNumber());
        body.put("group", pass.getBoardingGroup());
        body.put("seq", pass.getSequenceNumber());
        body.put("status", pass.getStatus().name());
        try {
            String unsigned = json.writeValueAsString(body);
            return unsigned.substring(0, unsigned.length() - 1) + ",\"sig\":\"" + sign(unsigned) + "\"}";
        } catch (Exception e) {
            throw new IllegalStateException("Could not build the boarding pass payload", e);
        }
    }

    /** True when the payload was signed by this platform and not changed afterwards. */
    public boolean verify(String payload) {
        int at = payload.lastIndexOf(",\"sig\":\"");
        if (at < 0 || !payload.endsWith("\"}")) return false;
        String unsigned = payload.substring(0, at) + "}";
        String signature = payload.substring(at + 8, payload.length() - 2);
        return MessageDigest.isEqual(sign(unsigned).getBytes(StandardCharsets.US_ASCII), signature.getBytes(StandardCharsets.US_ASCII));
    }

    private String sign(String unsigned) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(signingKey, "HmacSHA256"));
            return HexFormat.of().formatHex(mac.doFinal(unsigned.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            throw new IllegalStateException("Could not sign the boarding pass", e);
        }
    }

    private static String png(String payload) {
        try (ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            var matrix = new QRCodeWriter().encode(payload, BarcodeFormat.QR_CODE, 300, 300);
            MatrixToImageWriter.writeToStream(matrix, "PNG", output);
            return "data:image/png;base64," + Base64.getEncoder().encodeToString(output.toByteArray());
        } catch (Exception e) {
            throw new IllegalStateException("Could not render the boarding pass QR code", e);
        }
    }
}
