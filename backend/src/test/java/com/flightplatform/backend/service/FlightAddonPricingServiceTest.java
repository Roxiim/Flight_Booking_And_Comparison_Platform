package com.flightplatform.backend.service;

import com.flightplatform.backend.entity.Addon;
import com.flightplatform.backend.entity.Flight;
import com.flightplatform.backend.entity.FlightAddonPrice;
import com.flightplatform.backend.entity.FlightFare;
import com.flightplatform.backend.repository.AddonRepository;
import com.flightplatform.backend.repository.FlightFareRepository;
import com.flightplatform.backend.repository.FlightAddonPriceRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class FlightAddonPricingServiceTest {
    @Mock AddonRepository addons;
    @Mock FlightAddonPriceRepository prices;
    @Mock FlightFareRepository fares;
    @InjectMocks FlightAddonPricingService service;

    @Test
    void provisionsEveryPaidCatalogAddonForFlightWithoutReplacingExistingFlightPrices() {
        Flight flight = new Flight(); flight.setId(17L);
        Addon meal = addon(1L, "In-flight meal", "12.00");
        Addon wifi = addon(2L, "Onboard Wi-Fi", "8.00");
        Addon free = addon(3L, "Legacy free option", "0.00");
        when(addons.findAll()).thenReturn(List.of(meal, wifi, free));
        when(prices.existsByFlight_IdAndAddon_Id(17L, 1L)).thenReturn(false);
        when(prices.existsByFlight_IdAndAddon_Id(17L, 2L)).thenReturn(true);
        when(prices.save(any(FlightAddonPrice.class))).thenAnswer(invocation -> invocation.getArgument(0));

        service.provisionForFlight(flight, "eur");

        verify(prices, times(1)).save(argThat(offer -> offer.getFlight() == flight
                && offer.getAddon() == meal && offer.getPrice().equals(new BigDecimal("12.00"))
                && offer.getCurrency().equals("EUR")));
        verify(prices, never()).save(argThat(offer -> offer.getAddon() == wifi || offer.getAddon() == free));
    }

    @Test
    void catalogPricesInEurAreNotOfferedOnNonEurFlights() {
        // P-11: no EUR catalog price relabelled as another currency.
        Flight flight = new Flight(); flight.setId(18L);
        service.provisionForFlight(flight, "ron");
        verifyNoInteractions(prices);
    }

    @Test
    @SuppressWarnings("unchecked")
    void provisionsNewCatalogAddonForEveryFutureBookableFlightByReference() {
        // P-02: one query for the target flights, then inserts by reference (no per-flight lookups).
        jakarta.persistence.EntityManager entityManager = mock(jakarta.persistence.EntityManager.class);
        jakarta.persistence.TypedQuery<Object[]> query = mock(jakarta.persistence.TypedQuery.class);
        org.springframework.test.util.ReflectionTestUtils.setField(service, "entityManager", entityManager);
        when(entityManager.createQuery(anyString(), eq(Object[].class))).thenReturn(query);
        when(query.setParameter(anyString(), any())).thenReturn(query);
        when(query.getResultList()).thenReturn(List.<Object[]>of(new Object[]{22L, "ron"}));
        Flight flight = new Flight(); flight.setId(22L);
        Addon priority = addon(9L, "Priority boarding", "15.00");
        when(entityManager.getReference(Flight.class, 22L)).thenReturn(flight);
        when(entityManager.getReference(Addon.class, 9L)).thenReturn(priority);

        service.provisionForAllBaseFares(priority);

        verify(entityManager).persist(argThat(offer -> offer instanceof FlightAddonPrice o && o.getFlight() == flight && o.getAddon() == priority
                && o.getPrice().equals(new BigDecimal("15.00")) && o.getCurrency().equals("RON")));
        verify(entityManager, atLeastOnce()).flush();
        verify(entityManager, atLeastOnce()).clear();
        verifyNoInteractions(fares);
    }

    private static Addon addon(Long id, String name, String price) {
        Addon addon = new Addon(); addon.setId(id); addon.setName(name); addon.setPrice(new BigDecimal(price));
        addon.setCurrency("EUR"); return addon;
    }
}
