package com.flightplatform.backend.service;

import com.flightplatform.backend.exception.BusinessRuleException;

import java.time.LocalDate;

/** Shared passenger validation used by direct passenger changes and booking creation. */
final class PassengerValidation {
    private PassengerValidation() { }

    static void validateDateOfBirth(LocalDate dateOfBirth) {
        LocalDate today = LocalDate.now();
        if (dateOfBirth == null || dateOfBirth.isAfter(today)) {
            throw new BusinessRuleException("Passenger date of birth cannot be in the future");
        }
        if (dateOfBirth.isBefore(today.minusYears(120))) {
            throw new BusinessRuleException("Passenger must be 120 years old or younger");
        }
    }

    static String normalizePhone(String phoneNumber) {
        if (phoneNumber == null || phoneNumber.isBlank()) {
            throw new BusinessRuleException("Passenger phone number is required");
        }
        String normalized = phoneNumber.replaceAll("[\\s()-]", "");
        if (normalized.startsWith("00")) {
            normalized = "+" + normalized.substring(2);
        }
        if (!normalized.matches("\\+[1-9][0-9]{7,14}")) {
            throw new BusinessRuleException("Enter a valid international phone number with 8 to 15 digits");
        }
        return normalized;
    }
}
