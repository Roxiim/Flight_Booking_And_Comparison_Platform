package com.flightplatform.backend.service;

import com.flightplatform.backend.entity.User;
import com.flightplatform.backend.entity.UserRole;
import com.flightplatform.backend.exception.DuplicateResourceException;
import com.flightplatform.backend.repository.AirlineRepository;
import com.flightplatform.backend.repository.UserRepository;
import com.flightplatform.backend.security.Pbkdf2PasswordEncoder;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;
import java.util.Optional;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class UserServiceTest {
    @Mock UserRepository users;
    @Mock AirlineRepository airlines;
    @Spy Pbkdf2PasswordEncoder passwordEncoder = new Pbkdf2PasswordEncoder();
    @InjectMocks UserService service;

    @Test void createsUserWithNormalizedEmailAndHashedPassword() {
        User input = user();
        when(users.findByEmailIgnoreCase("student@example.com")).thenReturn(Optional.empty());
        when(users.save(input)).thenReturn(input);
        User saved = service.create(input);
        assertEquals("student@example.com", saved.getEmail());
        assertNotEquals("Long password!", saved.getPassword());
        assertTrue(saved.getPassword().startsWith("pbkdf2-sha256$"));
        verify(users).save(input);
    }

    @Test void rejectsDuplicateEmail() {
        User existing = user(); existing.setId(2L);
        when(users.findByEmailIgnoreCase("student@example.com")).thenReturn(Optional.of(existing));
        assertThrows(DuplicateResourceException.class, () -> service.create(user()));
        verify(users, never()).save(any());
    }

    @Test void updateCanLeavePasswordUnchanged() {
        User existing = user(); existing.setId(1L); existing.setPassword("existing-hash");
        User changes = user(); changes.setPassword(null);
        when(users.findById(1L)).thenReturn(Optional.of(existing));
        when(users.findByEmailIgnoreCase("student@example.com")).thenReturn(Optional.of(existing));
        when(users.save(existing)).thenReturn(existing);
        assertEquals("existing-hash", service.update(1L, changes).getPassword());
    }

    // C-14: account phone numbers use the same international format as passenger phones.
    @Test void rejectsInvalidPhoneNumberOnCreate() {
        User input = user(); input.setPhoneNumber("abc<script>");
        assertThrows(com.flightplatform.backend.exception.BusinessRuleException.class, () -> service.create(input));
        verify(users, never()).save(any());
    }

    @Test void normalizesValidPhoneNumberAndAllowsMissingPhoneOnCreate() {
        User withPhone = user(); withPhone.setPhoneNumber("0040 (721) 234-567");
        when(users.findByEmailIgnoreCase("student@example.com")).thenReturn(Optional.empty());
        when(users.save(any(User.class))).thenAnswer(invocation -> invocation.getArgument(0));
        assertEquals("+40721234567", service.create(withPhone).getPhoneNumber());
        User withoutPhone = user();
        assertNull(service.create(withoutPhone).getPhoneNumber());
    }

    @Test void updateRejectsAChangedInvalidPhoneButKeepsAnUnchangedLegacyValue() {
        User existing = user(); existing.setId(1L); existing.setEmail("student@example.com"); existing.setPhoneNumber("legacy-value");
        when(users.findById(1L)).thenReturn(Optional.of(existing));
        when(users.findByEmailIgnoreCase("student@example.com")).thenReturn(Optional.of(existing));
        when(users.save(existing)).thenReturn(existing);
        User unchanged = user(); unchanged.setPassword(null); unchanged.setPhoneNumber("legacy-value");
        assertEquals("legacy-value", service.update(1L, unchanged).getPhoneNumber());
        User changed = user(); changed.setPassword(null); changed.setPhoneNumber("12");
        assertThrows(com.flightplatform.backend.exception.BusinessRuleException.class, () -> service.update(1L, changed));
    }

    @Test void demoSeedPasswordHashIsCompatibleWithTheAuthenticationEncoder() {
        assertTrue(passwordEncoder.matches("DemoPass123!",
                "pbkdf2-sha256$310000$j0wqGQdjtdHiCWpzyEJfEA$S5hM2y0WCAVk0__FSlxutHVlVpbDbiYFXzS71TnXK58"));
    }

    private static User user() {
        User user = new User(); user.setFirstName("Test"); user.setLastName("Student");
        user.setEmail(" Student@Example.com "); user.setPassword("Long password!"); user.setRole(UserRole.CUSTOMER); return user;
    }
}
