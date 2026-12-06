package com.flightplatform.backend.service;

import com.flightplatform.backend.entity.Flight;
import com.flightplatform.backend.entity.FlightFare;
import com.flightplatform.backend.exception.BusinessRuleException;
import com.flightplatform.backend.exception.ResourceNotFoundException;
import com.flightplatform.backend.repository.BookingFlightRepository;
import com.flightplatform.backend.repository.FlightFareRepository;
import com.flightplatform.backend.repository.FlightRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.math.BigDecimal;
import java.util.List;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class FlightFareService {
    private final FlightFareRepository fareRepository;
    private final FlightRepository flightRepository;
    private final BookingFlightRepository bookingFlightRepository;
    private final FlightAddonPricingService addonPricingService;

    public FlightFare getById(Long id) { return fareRepository.findById(id).orElseThrow(() -> new ResourceNotFoundException("Flight fare", id)); }
    public List<FlightFare> getByFlight(Long flightId) {
        if (!flightRepository.existsById(flightId)) throw new ResourceNotFoundException("Flight", flightId);
        return fareRepository.findByFlight_Id(flightId);
    }
    public List<FlightFare> getAvailableFareOptions(Long flightId) {
        List<FlightFare> fares = getByFlight(flightId);
        List<FlightFare> marked = fares.stream().filter(FlightFare::isBaseTicket).toList();
        return marked.isEmpty() ? fares.stream().min(java.util.Comparator.comparing(FlightFare::getPrice)
                .thenComparing(FlightFare::getId)).stream().toList() : marked;
    }

    @Transactional
    public FlightFare create(Long flightId, FlightFare fare) {
        validate(fare);
        Flight flight = flightRepository.findById(flightId).orElseThrow(() -> new ResourceNotFoundException("Flight", flightId));
        FlightService.requireOpen(flight); // DA-5
        if (fareRepository.existsByFlight_IdAndBaseTicketTrue(flightId)) {
            throw new BusinessRuleException("An itinerary can have only one customer-facing base ticket");
        }
        fare.setId(null);
        fare.setFlight(flight);
        fare.setBaseTicket(true);
        normalize(fare);
        FlightFare saved = fareRepository.save(fare);
        flight.getFares().add(saved); // A-10: keep the loaded itinerary consistent for the response.
        addonPricingService.provisionForFlight(flight, saved.getCurrency());
        return saved;
    }

    @Transactional
    public FlightFare update(Long id, FlightFare changes) {
        validate(changes);
        FlightFare existing = getById(id);
        FlightService.requireOpen(existing.getFlight()); // DA-5
        // M-3: a generated flight whose price was set by hand is no longer repriced by schedule changes.
        if (existing.getFlight().getSchedule() != null) existing.getFlight().setScheduleDetached(true);
        if (bookingFlightRepository.existsByFare_Id(id)) {
            // BookingFlight.priceAtBooking preserves the historical price. Keep the other fare
            // terms and currency stable because they are not separately snapshotted today.
            if (!normalizeCurrency(existing.getCurrency()).equals(normalizeCurrency(changes.getCurrency()))
                    || !java.util.Objects.equals(existing.getChangesAllowed(), changes.getChangesAllowed())
                    || !java.util.Objects.equals(existing.getRefundAllowed(), changes.getRefundAllowed())) {
                throw new BusinessRuleException("A fare already used by a booking can only have its future price changed; currency and conditions are preserved");
            }
            existing.setPrice(changes.getPrice());
            return fareRepository.save(existing);
        }
        existing.setFareName("Base ticket");
        existing.setPrice(changes.getPrice());
        existing.setCurrency(normalizeCurrency(changes.getCurrency()));
        existing.setPersonalItemIncluded(true);
        existing.setPersonalItemLengthCm(40);
        existing.setPersonalItemWidthCm(30);
        existing.setPersonalItemHeightCm(20);
        existing.setCabinBagIncluded(false);
        existing.setCheckedBagsIncluded(0);
        existing.setCheckedBagWeightKg(null);
        existing.setChangesAllowed(changes.getChangesAllowed());
        existing.setRefundAllowed(changes.getRefundAllowed());
        FlightFare saved = fareRepository.save(existing);
        addonPricingService.updateCurrencyForFlight(existing.getFlight().getId(), saved.getCurrency());
        return saved;
    }

    @Transactional
    public void delete(Long id) {
        FlightFare fare = getById(id);
        // A-02: every itinerary keeps exactly one base ticket; it can be edited, never removed.
        if (fare.isBaseTicket()) throw new BusinessRuleException("The base ticket cannot be deleted; edit its price instead");
        if (bookingFlightRepository.existsByFare_Id(id)) throw new BusinessRuleException("Fare cannot be deleted after it has been used by a booking");
        fareRepository.delete(fare);
    }

    private static void validate(FlightFare fare) {
        if (fare == null) throw new BusinessRuleException("Fare is required");
        AirlineService.requireText(fare.getFareName(), "Fare name");
        // DA-3: the base ticket has a positive price with at most two decimals (DECIMAL(10,2)).
        if (fare.getPrice() == null || fare.getPrice().signum() <= 0 || fare.getPrice().stripTrailingZeros().scale() > 2) {
            throw new BusinessRuleException("Fare price must be greater than zero with at most two decimal places");
        }
        if (fare.getPrice().compareTo(new BigDecimal("99999999.99")) > 0) throw new BusinessRuleException("Fare price is too large");
        // DA-2: fares are priced in EUR, like the add-on catalog (P-11).
        if (!"EUR".equals(normalizeCurrency(fare.getCurrency()))) throw new BusinessRuleException("Fares are priced in EUR");
        if (fare.getCheckedBagsIncluded() != null && fare.getCheckedBagsIncluded() < 0) throw new BusinessRuleException("Included checked bags cannot be negative");
        BigDecimal weight = fare.getCheckedBagWeightKg();
        if (weight != null && weight.signum() < 0) throw new BusinessRuleException("Checked bag weight cannot be negative");
    }

    private static void normalize(FlightFare fare) {
        fare.setFareName("Base ticket");
        fare.setCurrency(normalizeCurrency(fare.getCurrency()));
        fare.setPersonalItemIncluded(true);
        fare.setPersonalItemLengthCm(40);
        fare.setPersonalItemWidthCm(30);
        fare.setPersonalItemHeightCm(20);
        fare.setCabinBagIncluded(false);
        fare.setCheckedBagsIncluded(0);
        fare.setCheckedBagWeightKg(null);
    }

    private static String normalizeCurrency(String value) { return value == null || value.isBlank() ? "EUR" : value.trim().toUpperCase(); }
}
