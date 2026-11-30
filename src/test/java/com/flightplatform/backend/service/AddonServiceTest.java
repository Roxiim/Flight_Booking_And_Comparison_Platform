package com.flightplatform.backend.service;

import com.flightplatform.backend.entity.Addon;
import com.flightplatform.backend.exception.BusinessRuleException;
import com.flightplatform.backend.repository.AddonRepository;
import com.flightplatform.backend.repository.BookingAddonRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import java.math.BigDecimal;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.any;

@ExtendWith(MockitoExtension.class)
class AddonServiceTest {
    @Mock AddonRepository addons;
    @Mock BookingAddonRepository bookingAddons;
    @Mock FlightAddonPricingService addonPricingService;
    @InjectMocks AddonService service;

    @Test void rejectsNegativeAddonPrice() {
        Addon addon = new Addon(); addon.setName("Bag"); addon.setPrice(new BigDecimal("-1"));
        assertThrows(BusinessRuleException.class, () -> service.create(addon));
        verifyNoInteractions(addons);
    }

    @Test void rejectsZeroPriceForPaidAddons() {
        Addon addon = new Addon(); addon.setName("Wi-Fi"); addon.setPrice(BigDecimal.ZERO);
        assertThrows(BusinessRuleException.class, () -> service.create(addon));
        verifyNoInteractions(addons);
    }

    @Test void provisionsNewPaidAddonAcrossExistingBookableFlights() {
        Addon addon = new Addon(); addon.setName("Wi-Fi"); addon.setPrice(new BigDecimal("8.00"));
        when(addons.save(any(Addon.class))).thenAnswer(invocation -> invocation.getArgument(0));

        Addon created = service.create(addon);

        verify(addonPricingService).provisionForAllBaseFares(created);
    }
}
