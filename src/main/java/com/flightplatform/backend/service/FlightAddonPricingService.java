package com.flightplatform.backend.service;

import com.flightplatform.backend.entity.Addon;
import com.flightplatform.backend.entity.Flight;
import com.flightplatform.backend.entity.FlightAddonPrice;
import com.flightplatform.backend.entity.FlightFare;
import com.flightplatform.backend.repository.AddonRepository;
import com.flightplatform.backend.repository.FlightFareRepository;
import com.flightplatform.backend.repository.FlightAddonPriceRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Locale;

/** Creates missing per-flight prices from the configured add-on catalog defaults. */
@Service
@RequiredArgsConstructor
public class FlightAddonPricingService {
    private final AddonRepository addonRepository;
    private final FlightAddonPriceRepository priceRepository;
    private final FlightFareRepository fareRepository;

    @Transactional
    public void provisionForFlight(Flight flight, String currency) {
        String normalizedCurrency = currency == null || currency.isBlank()
                ? "EUR" : currency.trim().toUpperCase(Locale.ROOT);
        List<Addon> catalog = addonRepository.findAll();
        for (Addon addon : catalog) {
            if (addon.getPrice() == null || addon.getPrice().signum() <= 0
                    || priceRepository.existsByFlight_IdAndAddon_Id(flight.getId(), addon.getId())) {
                continue;
            }
            FlightAddonPrice offer = new FlightAddonPrice();
            offer.setFlight(flight);
            offer.setAddon(addon);
            offer.setPrice(addon.getPrice());
            offer.setCurrency(normalizedCurrency);
            priceRepository.save(offer);
        }
    }

    /** Applies a newly created catalog option to every currently bookable flight that lacks its own offer. */
    @Transactional
    public void provisionForAllBaseFares(Addon addon) {
        if (addon.getPrice() == null || addon.getPrice().signum() <= 0) return;
        for (FlightFare fare : fareRepository.findByBaseTicketTrue()) {
            Flight flight = fare.getFlight();
            if (priceRepository.existsByFlight_IdAndAddon_Id(flight.getId(), addon.getId())) continue;
            FlightAddonPrice offer = new FlightAddonPrice();
            offer.setFlight(flight);
            offer.setAddon(addon);
            offer.setPrice(addon.getPrice());
            offer.setCurrency(normalizeCurrency(fare.getCurrency()));
            priceRepository.save(offer);
        }
    }

    @Transactional
    public void updateCurrencyForFlight(Long flightId, String currency) {
        String normalizedCurrency = normalizeCurrency(currency);
        List<FlightAddonPrice> offers = priceRepository.findByFlight_Id(flightId);
        offers.forEach(offer -> offer.setCurrency(normalizedCurrency));
        priceRepository.saveAll(offers);
    }

    private static String normalizeCurrency(String currency) {
        return currency == null || currency.isBlank() ? "EUR" : currency.trim().toUpperCase(Locale.ROOT);
    }
}
