package com.flightplatform.backend.service;

import com.flightplatform.backend.entity.Airline;
import com.flightplatform.backend.entity.User;
import com.flightplatform.backend.entity.UserRole;
import com.flightplatform.backend.exception.DuplicateResourceException;
import com.flightplatform.backend.exception.ResourceNotFoundException;
import com.flightplatform.backend.exception.BusinessRuleException;
import com.flightplatform.backend.repository.AirlineRepository;
import com.flightplatform.backend.repository.UserRepository;
import com.flightplatform.backend.security.Pbkdf2PasswordEncoder;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.util.List;
import java.util.Locale;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class UserService {
    private final UserRepository userRepository;
    private final AirlineRepository airlineRepository;
    private final Pbkdf2PasswordEncoder passwordEncoder;

    public User getById(Long id) { return userRepository.findById(id).orElseThrow(() -> new ResourceNotFoundException("User", id)); }
    public List<User> getAll() { return userRepository.findAll(); }

    public User getByEmail(String email) {
        String normalized = normalizeEmail(email);
        return userRepository.findByEmailIgnoreCase(normalized)
                .orElseThrow(() -> new ResourceNotFoundException("User not found with email: " + normalized));
    }

    @Transactional
    public User create(User user) {
        validate(user, true);
        user.setId(null);
        user.setEmail(normalizeEmail(user.getEmail()));
        user.setPhoneNumber(normalizeOptionalPhone(user.getPhoneNumber()));
        if (user.getActive() == null) user.setActive(true);
        enforceRoleAirlineCoherence(user);
        ensureEmailAvailable(user.getEmail(), null);
        attachManagedAirline(user);
        user.setPassword(passwordEncoder.encode(user.getPassword()));
        return userRepository.save(user);
    }

    @Transactional
    public User update(Long id, User changes) { return update(id, changes, null); }

    /** {@code actorId}: the signed-in user making the change (DD-7: nobody suspends or demotes their own account). */
    @Transactional
    public User update(Long id, User changes, Long actorId) {
        validate(changes, false);
        User existing = getById(id);
        enforceRoleAirlineCoherence(changes);
        protectPlatformAdmins(existing, changes, actorId);
        // P-13: the own email (the JWT subject) changes only through /users/me, which issues a new token.
        if (actorId != null && actorId.equals(id) && !normalizeEmail(changes.getEmail()).equals(existing.getEmail())) {
            throw new BusinessRuleException("Change your own email from My profile");
        }
        String email = normalizeEmail(changes.getEmail());
        ensureEmailAvailable(email, id);
        existing.setFirstName(changes.getFirstName().trim());
        existing.setLastName(changes.getLastName().trim());
        existing.setEmail(email);
        String phone = AirlineService.trimToNull(changes.getPhoneNumber());
        // Unchanged legacy values are kept so that old accounts remain editable; any new value must be valid.
        existing.setPhoneNumber(java.util.Objects.equals(phone, existing.getPhoneNumber()) ? phone : normalizeOptionalPhone(phone));
        existing.setRole(changes.getRole());
        if (changes.getActive() != null) existing.setActive(changes.getActive());
        if (changes.getAirline() == null) {
            existing.setAirline(null);
        } else {
            User airlineHolder = new User();
            airlineHolder.setAirline(changes.getAirline());
            attachManagedAirline(airlineHolder);
            existing.setAirline(airlineHolder.getAirline());
        }
        if (changes.getPassword() != null && !changes.getPassword().isBlank()) {
            existing.setPassword(passwordEncoder.encode(changes.getPassword()));
        }
        return userRepository.save(existing);
    }

    /**
     * T-D2: a user updates their own name, phone, email and password. Changing the email (the login and JWT subject)
     * or the password requires the current password. Role, airline and account status are never touched here.
     */
    @Transactional
    public User updateOwnProfile(Long userId, com.flightplatform.backend.dto.UserDtos.ProfileUpdateRequest request) {
        User existing = getById(userId);
        String firstName = AirlineService.requireText(request.firstName(), "First name");
        String lastName = AirlineService.requireText(request.lastName(), "Last name");
        String email = normalizeEmail(request.email());
        if (!email.matches("^[^\\s@]+@[^\\s@]+\\.[^\\s@]+$")) throw new BusinessRuleException("A valid email address is required");
        boolean emailChanged = !email.equals(existing.getEmail());
        boolean passwordChanged = request.newPassword() != null && !request.newPassword().isBlank();
        if (emailChanged || passwordChanged) {
            if (request.currentPassword() == null || request.currentPassword().isBlank()) {
                throw new BusinessRuleException("Enter your current password to change your email or password");
            }
            if (!passwordEncoder.matches(request.currentPassword(), existing.getPassword())) {
                throw new BusinessRuleException("The current password is incorrect");
            }
        }
        if (emailChanged) ensureEmailAvailable(email, userId);
        if (passwordChanged && (request.newPassword().length() < 12 || request.newPassword().length() > 128)) {
            throw new BusinessRuleException("Password must contain between 12 and 128 characters");
        }
        String phone = AirlineService.trimToNull(request.phoneNumber());
        existing.setFirstName(firstName);
        existing.setLastName(lastName);
        existing.setEmail(email);
        existing.setPhoneNumber(java.util.Objects.equals(phone, existing.getPhoneNumber()) ? phone : normalizeOptionalPhone(phone));
        if (passwordChanged) existing.setPassword(passwordEncoder.encode(request.newPassword()));
        return userRepository.save(existing);
    }

    /** T-D13a: an airline admin always belongs to an airline; customers and platform admins never do. */
    private static void enforceRoleAirlineCoherence(User user) {
        if (user.getRole() == UserRole.AIRLINE_ADMIN) {
            if (user.getAirline() == null || user.getAirline().getId() == null) {
                throw new BusinessRuleException("An airline admin must be assigned to an airline");
            }
        } else {
            user.setAirline(null);
        }
    }

    /** T-D13b/c: an active platform admin is never removed by itself, and at least one active platform admin always remains. */
    private void protectPlatformAdmins(User existing, User changes, Long actorId) {
        boolean activeAdminNow = existing.getRole() == UserRole.PLATFORM_ADMIN && !Boolean.FALSE.equals(existing.getActive());
        Boolean nextActive = changes.getActive() == null ? existing.getActive() : changes.getActive();
        boolean activeAdminAfter = changes.getRole() == UserRole.PLATFORM_ADMIN && !Boolean.FALSE.equals(nextActive);
        if (!activeAdminNow || activeAdminAfter) return;
        if (actorId != null && actorId.equals(existing.getId())) {
            throw new BusinessRuleException("You cannot suspend or demote your own account");
        }
        if (userRepository.countByRoleAndActiveTrue(UserRole.PLATFORM_ADMIN) <= 1) {
            throw new BusinessRuleException("At least one active platform admin must remain");
        }
    }

    private void attachManagedAirline(User user) {
        Airline airline = user.getAirline();
        if (airline == null) return;
        if (airline.getId() == null) throw new BusinessRuleException("An existing airline must be selected for this user");
        user.setAirline(airlineRepository.findById(airline.getId())
                .orElseThrow(() -> new ResourceNotFoundException("Airline", airline.getId())));
    }

    private void ensureEmailAvailable(String email, Long currentId) {
        userRepository.findByEmailIgnoreCase(email).ifPresent(found -> {
            if (!found.getId().equals(currentId)) throw new DuplicateResourceException("Email is already registered");
        });
    }

    private static void validate(User user, boolean passwordRequired) {
        if (user == null) throw new BusinessRuleException("User is required");
        AirlineService.requireText(user.getFirstName(), "First name");
        AirlineService.requireText(user.getLastName(), "Last name");
        String email = normalizeEmail(user.getEmail());
        if (!email.matches("^[^\\s@]+@[^\\s@]+\\.[^\\s@]+$")) throw new BusinessRuleException("A valid email address is required");
        if (user.getRole() == null) throw new BusinessRuleException("User role is required");
        if (passwordRequired && (user.getPassword() == null || user.getPassword().isBlank())) {
            throw new BusinessRuleException("Password is required");
        }
        if (user.getPassword() != null && !user.getPassword().isBlank()
                && (user.getPassword().length() < 12 || user.getPassword().length() > 128)) {
            throw new BusinessRuleException("Password must contain between 12 and 128 characters");
        }
    }

    /** Account phone numbers are optional, but when present they use the passenger phone format (+ and 8-15 digits). */
    static String normalizeOptionalPhone(String phone) {
        String value = AirlineService.trimToNull(phone);
        return value == null ? null : PassengerValidation.normalizePhone(value);
    }

    private static String normalizeEmail(String email) { return AirlineService.requireText(email, "Email").toLowerCase(Locale.ROOT); }

}
