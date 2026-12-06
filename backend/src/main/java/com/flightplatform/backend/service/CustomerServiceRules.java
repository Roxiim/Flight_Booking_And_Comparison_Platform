package com.flightplatform.backend.service;

import com.flightplatform.backend.entity.Addon;
import com.flightplatform.backend.entity.Service;

import java.util.Collection;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

/**
 * Which descriptive services a customer sees (audit 03, after group 5, option A): only services attached to the
 * flight, and never a descriptive service named like a paid add-on (or "Seat selection"), because that product is
 * offered with its price instead of as an included service. Used by the search, the bookable itinerary and
 * GET /flights/{id}/services, so all customer views show the same list. Admin screens still show every attached service.
 */
final class CustomerServiceRules {
    private CustomerServiceRules() { }

    static Set<String> paidProductNames(Collection<Addon> addons) {
        Set<String> names = new HashSet<>();
        addons.forEach(addon -> { if (addon.getName() != null) names.add(normalize(addon.getName())); });
        names.add("seat selection"); // seat charges are represented by the aircraft seat map
        return names;
    }

    static boolean visibleToCustomers(Service service, Set<String> paidProductNames) {
        return service.getName() != null && !paidProductNames.contains(normalize(service.getName()));
    }

    private static String normalize(String name) {
        return name.trim().toLowerCase(Locale.ROOT);
    }
}
