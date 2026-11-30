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

        service.provisionForFlight(flight, "ron");

        verify(prices, times(1)).save(argThat(offer -> offer.getFlight() == flight
                && offer.getAddon() == meal && offer.getPrice().equals(new BigDecimal("12.00"))
                && offer.getCurrency().equals("RON")));
        verify(prices, never()).save(argThat(offer -> offer.getAddon() == wifi || offer.getAddon() == free));
    }

    @Test
    void provisionsNewCatalogAddonForEveryExistingBookableFlight() {
        Flight flight = new Flight(); flight.setId(22L);
        FlightFare fare = new FlightFare(); fare.setFlight(flight); fare.setCurrency("ron");
        Addon priority = addon(9L, "Priority boarding", "15.00");
        when(fares.findByBaseTicketTrue()).thenReturn(List.of(fare));
        when(prices.existsByFlight_IdAndAddon_Id(22L, 9L)).thenReturn(false);
        when(prices.save(any(FlightAddonPrice.class))).thenAnswer(invocation -> invocation.getArgument(0));

        service.provisionForAllBaseFares(priority);

        verify(prices).save(argThat(offer -> offer.getFlight() == flight && offer.getAddon() == priority
                && offer.getPrice().equals(new BigDecimal("15.00")) && offer.getCurrency().equals("RON")));
    }

    private static Addon addon(Long id, String name, String price) {
        Addon addon = new Addon(); addon.setId(id); addon.setName(name); addon.setPrice(new BigDecimal(price));
        addon.setCurrency("EUR"); return addon;
    }
}
