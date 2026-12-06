package com.flightplatform.backend.repository;

import com.flightplatform.backend.entity.User;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.Optional;

public interface UserRepository extends JpaRepository<User, Long> {
    Optional<User> findByEmail(String email);
    Optional<User> findByEmailIgnoreCase(String email);
    boolean existsByEmailIgnoreCase(String email);
    boolean existsByAirline_Id(Long airlineId);
    long countByRoleAndActiveTrue(com.flightplatform.backend.entity.UserRole role);

    /** P-17: server-side filters for the platform admin user directory. */
    @org.springframework.data.jpa.repository.Query("select u from User u where (:role is null or u.role = :role) and (:search is null or lower(u.email) like concat('%', :search, '%') "
            + "or lower(concat(u.firstName, ' ', u.lastName)) like concat('%', :search, '%'))")
    org.springframework.data.domain.Page<User> searchDirectory(@org.springframework.data.repository.query.Param("search") String search, @org.springframework.data.repository.query.Param("role") com.flightplatform.backend.entity.UserRole role,
                                                             org.springframework.data.domain.Pageable pageable);
}
