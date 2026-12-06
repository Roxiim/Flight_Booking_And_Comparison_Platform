package com.flightplatform.backend.service;

import com.flightplatform.backend.entity.FlightFare;
import com.flightplatform.backend.exception.BusinessRuleException;
import com.flightplatform.backend.repository.BookingFlightRepository;
import com.flightplatform.backend.repository.FlightFareRepository;
import com.flightplatform.backend.repository.FlightRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import java.math.BigDecimal;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.any;
import java.util.Optional;

@ExtendWith(MockitoExtension.class)
class FlightFareServiceTest {
    @Mock FlightFareRepository fares;
    @Mock FlightRepository flights;
    @Mock BookingFlightRepository bookings;
    @Mock FlightAddonPricingService addonPricingService;
    @InjectMocks FlightFareService service;

    @Test void rejectsNegativeFarePrice() {
        FlightFare fare = new FlightFare(); fare.setFareName("Basic"); fare.setPrice(new BigDecimal("-1.00"));
        assertThrows(BusinessRuleException.class, () -> service.create(1L, fare));
        verifyNoInteractions(flights);
    }

    @Test void rejectsNegativeIncludedBags() {
        FlightFare fare = new FlightFare(); fare.setFareName("Basic"); fare.setPrice(BigDecimal.ZERO); fare.setCheckedBagsIncluded(-1);
        assertThrows(BusinessRuleException.class, () -> service.update(5L, fare));
        verify(fares, never()).save(any());
    }

    @Test void allowsFuturePriceChangeWithoutRewritingUsedFareTerms() {
        FlightFare stored = new FlightFare(); stored.setId(5L); stored.setFareName("Base ticket");
        com.flightplatform.backend.entity.Flight openFlight = new com.flightplatform.backend.entity.Flight();
        openFlight.setStatus(com.flightplatform.backend.entity.FlightStatus.SCHEDULED); stored.setFlight(openFlight);
        stored.setPrice(new BigDecimal("80.00")); stored.setCurrency("EUR"); stored.setChangesAllowed(false); stored.setRefundAllowed(false);
        FlightFare changes = new FlightFare(); changes.setFareName("Flexible"); changes.setPrice(BigDecimal.TEN);
        changes.setCurrency("EUR"); changes.setChangesAllowed(false); changes.setRefundAllowed(false);
        when(fares.findById(5L)).thenReturn(Optional.of(stored));
        when(bookings.existsByFare_Id(5L)).thenReturn(true);
        when(fares.save(stored)).thenReturn(stored);
        FlightFare result = service.update(5L, changes);
        assertEquals(new BigDecimal("10"), result.getPrice());
        assertEquals("EUR", result.getCurrency());
        assertFalse(result.getChangesAllowed());
        assertFalse(result.getRefundAllowed());
        verify(fares).save(stored);
    }
}
