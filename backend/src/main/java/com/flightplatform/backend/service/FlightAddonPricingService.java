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
        // P-11: catalog prices are in EUR, so they are offered only on EUR fares (no silent relabelling).
        if (!"EUR".equals(normalizedCurrency)) return;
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

    /** Rows written between two flush/clear calls, so the persistence context stays small (P-02). */
    static final int PROVISIONING_BATCH = 500;

    @jakarta.persistence.PersistenceContext
    private jakarta.persistence.EntityManager entityManager;

    /**
     * Applies a newly created catalog option to every future, bookable flight that lacks its own offer.
     * P-02: one query for the target flights, then batched inserts by reference; no per-flight lookups,
     * so Hibernate never auto-flushes a growing session. Past flights are not touched.
     */
    @Transactional
    public void provisionForAllBaseFares(Addon addon) {
        if (addon.getPrice() == null || addon.getPrice().signum() <= 0) return;
        List<Object[]> targets = entityManager.createQuery(
                        "select f.id, ff.currency from FlightFare ff join ff.flight f "
                                + "where ff.baseTicket = true and upper(ff.currency) = 'EUR' and f.departureTime > :now and f.status in :bookable "
                                + "and not exists (select p.id from FlightAddonPrice p where p.flight = f and p.addon.id = :addonId)", Object[].class)
                .setParameter("now", java.time.LocalDateTime.now())
                .setParameter("bookable", List.of(com.flightplatform.backend.entity.FlightStatus.SCHEDULED, com.flightplatform.backend.entity.FlightStatus.DELAYED))
                .setParameter("addonId", addon.getId())
                .getResultList();
        Long addonId = addon.getId();
        java.math.BigDecimal price = addon.getPrice();
        int pending = 0;
        for (Object[] row : targets) {
            FlightAddonPrice offer = new FlightAddonPrice();
            offer.setFlight(entityManager.getReference(Flight.class, row[0]));
            offer.setAddon(entityManager.getReference(Addon.class, addonId));
            offer.setPrice(price);
            offer.setCurrency(normalizeCurrency((String) row[1]));
            entityManager.persist(offer);
            if (++pending % PROVISIONING_BATCH == 0) { entityManager.flush(); entityManager.clear(); }
        }
        entityManager.flush();
        entityManager.clear();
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
