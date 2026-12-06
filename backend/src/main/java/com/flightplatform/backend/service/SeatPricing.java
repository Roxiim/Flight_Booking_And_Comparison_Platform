package com.flightplatform.backend.service;

import com.flightplatform.backend.entity.Addon;
import com.flightplatform.backend.entity.Aircraft;
import com.flightplatform.backend.entity.AircraftSeat;
import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * Check-in phase 1 (D-CI-2): every seat has a price. A seat costs the aircraft's standard seat price plus the seat's
 * surcharge ({@code aircraft_seats.additional_price}); a passenger with Priority Boarding on that direction pays only
 * the surcharge, so a STANDARD seat is free for them. Prices are always computed here, never taken from the client.
 */
public final class SeatPricing {
    private SeatPricing() { }

    public static BigDecimal standard(Aircraft aircraft) {
        return money(aircraft == null ? null : aircraft.getStandardSeatPrice());
    }

    public static BigDecimal surcharge(AircraftSeat seat) {
        return money(seat.getAdditionalPrice());
    }

    public static BigDecimal price(AircraftSeat seat) {
        return standard(seat.getAircraft()).add(surcharge(seat));
    }

    public static BigDecimal price(AircraftSeat seat, boolean priorityBoarding) {
        return priorityBoarding ? surcharge(seat) : price(seat);
    }

    public static boolean isPriorityBoarding(Addon addon) {
        return addon != null && AddonCodes.PRIORITY_BOARDING.equals(addon.getCode());
    }

    private static BigDecimal money(BigDecimal value) {
        return (value == null ? BigDecimal.ZERO : value).setScale(2, RoundingMode.HALF_UP);
    }
}
