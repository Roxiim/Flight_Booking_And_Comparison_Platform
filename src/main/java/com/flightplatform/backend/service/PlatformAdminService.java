package com.flightplatform.backend.service;

import com.flightplatform.backend.dto.DtoMapper;
import com.flightplatform.backend.dto.FlightDtos;
import com.flightplatform.backend.dto.PageResponse;
import com.flightplatform.backend.dto.PlatformAdminDtos;
import com.flightplatform.backend.entity.*;
import com.flightplatform.backend.exception.ResourceNotFoundException;
import com.flightplatform.backend.repository.*;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import jakarta.persistence.criteria.Predicate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class PlatformAdminService {
    private final UserRepository userRepository;
    private final AirlineRepository airlineRepository;
    private final FlightRepository flightRepository;
    private final BookingRepository bookingRepository;
    private final PassengerRepository passengerRepository;
    private final PaymentRepository paymentRepository;

    public PlatformAdminDtos.Dashboard dashboard() {
        LocalDateTime now = LocalDateTime.now();
        List<PlatformAdminDtos.BookingSummary> recent = bookingRepository
                .findAll(PageRequest.of(0, 8, Sort.by(Sort.Direction.DESC, "createdAt")))
                .stream().map(this::summary).toList();
        List<PlatformAdminDtos.Revenue> revenue = paymentRepository.completedRevenueByCurrency().stream()
                .map(row -> new PlatformAdminDtos.Revenue(row.getCurrency(), row.getTotal())).toList();
        return new PlatformAdminDtos.Dashboard(userRepository.count(), airlineRepository.count(), flightRepository.count(),
                flightRepository.countByDepartureTimeAfterAndStatusIn(now, List.of(FlightStatus.SCHEDULED, FlightStatus.DELAYED)),
                bookingRepository.count(), passengerRepository.count(), revenue, recent);
    }

    public PageResponse<FlightDtos.SummaryResponse> flights(String search, FlightStatus status, Long airlineId,
            String origin, String destination, Pageable pageable) {
        String term = normalize(search);
        String from = normalize(origin);
        String to = normalize(destination);
        Specification<Flight> spec = (root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            if (status != null) predicates.add(cb.equal(root.get("status"), status));
            if (airlineId != null) predicates.add(cb.equal(root.get("airline").get("id"), airlineId));
            if (from != null) predicates.add(cb.equal(cb.upper(root.get("originAirport").get("iataCode")), from));
            if (to != null) predicates.add(cb.equal(cb.upper(root.get("destinationAirport").get("iataCode")), to));
            if (term != null) predicates.add(cb.or(
                    cb.like(cb.lower(root.get("flightNumber")), "%" + term + "%"),
                    cb.like(cb.lower(root.get("airline").get("name")), "%" + term + "%"),
                    cb.like(cb.lower(root.get("originAirport").get("iataCode")), "%" + term + "%"),
                    cb.like(cb.lower(root.get("destinationAirport").get("iataCode")), "%" + term + "%")));
            return cb.and(predicates.toArray(Predicate[]::new));
        };
        Page<Flight> page = flightRepository.findAll(spec, pageable);
        page.getContent().forEach(flight -> {
            flight.getAirline().getName(); flight.getAircraft().getModel();
            flight.getOriginAirport().getIataCode(); flight.getDestinationAirport().getIataCode();
            flight.getFares().size();
            flight.getSegments().forEach(segment -> {
                segment.getAirline().getName(); segment.getAircraft().getModel();
                segment.getOriginAirport().getIataCode(); segment.getDestinationAirport().getIataCode();
            });
        });
        return PageResponse.from(page, DtoMapper::flightSummary);
    }

    public FlightDtos.DetailsResponse flight(Long id) {
        return DtoMapper.flightDetails(flightRepository.findWithDetailsById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Flight", id)));
    }

    public PageResponse<PlatformAdminDtos.BookingSummary> bookings(String search, BookingStatus status, Pageable pageable) {
        return PageResponse.from(bookingRepository.findForPlatformAdmin(normalize(search), status, pageable), this::summary);
    }

    public PlatformAdminDtos.BookingDetails booking(Long id) {
        Booking booking = bookingRepository.findById(id).orElseThrow(() -> new ResourceNotFoundException("Booking", id));
        List<String> passengers = passengerRepository.findByBooking_Id(id).stream()
                .map(p -> p.getFirstName() + " " + p.getLastName()).toList();
        List<PlatformAdminDtos.BookingFlightSummary> flights = booking.getBookingFlights().stream().map(bf -> {
            Flight flight = bf.getFlight();
            return new PlatformAdminDtos.BookingFlightSummary(bf.getId(), flight.getFlightNumber(),
                    flight.getOriginAirport().getIataCode() + " → " + flight.getDestinationAirport().getIataCode(),
                    flight.getDepartureTime(), flight.getArrivalTime(), flight.getAirline().getName(),
                    bf.getFare().getFareName(), bf.getPriceAtBooking());
        }).toList();
        List<PlatformAdminDtos.PaymentSummary> payments = paymentRepository.findByBooking_Id(id).stream()
                .map(p -> new PlatformAdminDtos.PaymentSummary(p.getId(), p.getAmount(), p.getCurrency(),
                        p.getPaymentMethod(), p.getStatus(), p.getPaymentDate())).toList();
        return new PlatformAdminDtos.BookingDetails(summary(booking), passengers, flights, payments);
    }

    private PlatformAdminDtos.BookingSummary summary(Booking booking) {
        User customer = booking.getUser();
        return new PlatformAdminDtos.BookingSummary(booking.getId(), booking.getBookingReference(), booking.getStatus(),
                booking.getTotalPrice(), booking.getCurrency(), booking.getCreatedAt(),
                customer.getFirstName() + " " + customer.getLastName(), customer.getEmail(),
                Math.toIntExact(passengerRepository.countByBooking_Id(booking.getId())),
                booking.getPayments().stream().map(Payment::getStatus).toList());
    }

    private static String normalize(String value) {
        if (value == null || value.isBlank()) return null;
        return value.trim().toLowerCase(Locale.ROOT);
    }
}
