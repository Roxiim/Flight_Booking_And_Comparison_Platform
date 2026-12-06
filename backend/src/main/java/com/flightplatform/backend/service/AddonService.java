package com.flightplatform.backend.service;

import com.flightplatform.backend.entity.Addon;
import com.flightplatform.backend.entity.AddonType;
import com.flightplatform.backend.exception.BusinessRuleException;
import com.flightplatform.backend.exception.ResourceNotFoundException;
import com.flightplatform.backend.repository.AddonRepository;
import com.flightplatform.backend.repository.BookingAddonRepository;
import com.flightplatform.backend.repository.FlightAddonPriceRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.math.BigDecimal;
import java.util.List;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class AddonService {
    private final AddonRepository addonRepository;
    private final BookingAddonRepository bookingAddonRepository;
    private final FlightAddonPriceRepository flightAddonPriceRepository;
    static final String CATALOG_CURRENCY = "EUR";
    private final FlightAddonPricingService addonPricingService;

    public Addon getById(Long id) { return addonRepository.findById(id).orElseThrow(() -> new ResourceNotFoundException("Add-on", id)); }
    public List<Addon> getAvailableAddons() { return addonRepository.findAll(); }

    @Transactional
    public Addon create(Addon addon) {
        validate(addon);
        addon.setId(null);
        addon.setCode(null); // system codes come only from migrations (V13), never from the API
        normalize(addon);
        // P-20: one catalog entry per name (case-insensitive).
        if (addonRepository.existsByNameIgnoreCase(addon.getName())) throw new com.flightplatform.backend.exception.DuplicateResourceException("An add-on with this name already exists");
        Addon saved = addonRepository.save(addon);
        addonPricingService.provisionForAllBaseFares(saved);
        return saved;
    }

    @Transactional
    public Addon update(Long id, Addon changes) {
        validate(changes);
        Addon existing = getById(id);
        if (addonRepository.existsByNameIgnoreCaseAndIdNot(changes.getName().trim(), id)) throw new com.flightplatform.backend.exception.DuplicateResourceException("An add-on with this name already exists");
        existing.setName(changes.getName().trim());
        existing.setDescription(AirlineService.trimToNull(changes.getDescription()));
        existing.setPrice(changes.getPrice());
        existing.setCurrency(normalizeCurrency(changes.getCurrency()));
        existing.setAddonType(changes.getAddonType() == null ? existing.getAddonType() : changes.getAddonType());
        existing.setBaggageWeightKg(existing.getAddonType() == AddonType.BAGGAGE ? changes.getBaggageWeightKg() : null);
        validateTypeAndWeight(existing);
        return addonRepository.save(existing);
    }

    @Transactional
    public void delete(Long id) {
        Addon addon = getById(id);
        // Check-in phase 1 (c): a system add-on (stable code) is looked up by the check-in rules and must stay.
        if (addon.getCode() != null) throw new BusinessRuleException(addon.getName() + " is a system add-on used by online check-in and cannot be deleted");
        // DD-2 = A: a booked add-on stays (booking history); otherwise its per-flight prices go with it.
        if (bookingAddonRepository.existsByAddon_Id(id)) throw new BusinessRuleException("Add-on cannot be deleted because it is part of existing bookings");
        flightAddonPriceRepository.deleteAllForAddon(id);
        addonRepository.deleteById(id);
    }

    private static void validate(Addon addon) {
        if (addon == null) throw new BusinessRuleException("Add-on is required");
        AirlineService.requireText(addon.getName(), "Add-on name");
        if (addon.getPrice() == null || addon.getPrice().signum() <= 0) throw new BusinessRuleException("Paid add-on price must be greater than zero");
        if (addon.getCurrency() != null && addon.getCurrency().length() != 3) throw new BusinessRuleException("Currency must contain three characters");
        // P-11: catalog prices are in EUR and are offered only on EUR fares.
        if (!CATALOG_CURRENCY.equals(normalizeCurrency(addon.getCurrency()))) throw new BusinessRuleException("Catalog add-on prices are in EUR");
        if (addon.getAddonType() == null) addon.setAddonType(AddonType.OTHER);
        validateTypeAndWeight(addon);
    }

    /** P-10: baggage add-ons carry their weight; other add-ons have none. */
    private static void validateTypeAndWeight(Addon addon) {
        if (addon.getAddonType() == AddonType.BAGGAGE) {
            if (addon.getBaggageWeightKg() == null || addon.getBaggageWeightKg() <= 0 || addon.getBaggageWeightKg() > 50) {
                throw new BusinessRuleException("A baggage add-on needs a weight between 1 and 50 kg");
            }
        } else if (addon.getBaggageWeightKg() != null) {
            throw new BusinessRuleException("Only baggage add-ons have a weight");
        }
    }
    private static void normalize(Addon addon) {
        addon.setName(addon.getName().trim());
        addon.setDescription(AirlineService.trimToNull(addon.getDescription()));
        addon.setCurrency(normalizeCurrency(addon.getCurrency()));
    }
    private static String normalizeCurrency(String value) { return value == null || value.isBlank() ? "EUR" : value.trim().toUpperCase(); }
}
