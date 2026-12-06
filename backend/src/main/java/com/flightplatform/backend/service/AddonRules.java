package com.flightplatform.backend.service;

import com.flightplatform.backend.entity.Addon;
import com.flightplatform.backend.entity.AddonType;
import com.flightplatform.backend.exception.BusinessRuleException;

/** Shared add-on selection rules for booking creation and later add-on changes. */
public final class AddonRules {
    public static final int MAX_BAGGAGE_QUANTITY = 3;

    private AddonRules() { }

    /** Every add-on belongs to one passenger; baggage allows up to three pieces, everything else exactly one. */
    public static void validateSelection(Addon addon, Integer quantity, boolean passengerSelected) {
        if (quantity == null || quantity <= 0) throw new BusinessRuleException("Add-on quantity must be positive");
        if (!passengerSelected) throw new BusinessRuleException("Each add-on must be selected for a specific passenger");
        int max = addon.getAddonType() == AddonType.BAGGAGE ? MAX_BAGGAGE_QUANTITY : 1;
        if (quantity > max) {
            throw new BusinessRuleException(max == 1
                    ? "This add-on can be selected only once per passenger"
                    : "At most " + max + " pieces of this baggage option can be selected per passenger");
        }
    }
}
