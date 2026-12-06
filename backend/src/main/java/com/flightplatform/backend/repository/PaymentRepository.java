package com.flightplatform.backend.repository;

import com.flightplatform.backend.entity.Payment;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import java.util.Optional;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import java.math.BigDecimal;

public interface PaymentRepository extends JpaRepository<Payment, Long> {
    interface CurrencyRevenue { String getCurrency(); BigDecimal getTotal(); }
    List<Payment> findByBooking_Id(Long bookingId);
    /** V14: the payment of a check-in order (idempotent replays return it). */
    Optional<Payment> findFirstByCheckinOrder_IdOrderByIdDesc(Long checkinOrderId);
    List<Payment> findByBooking_IdInOrderByIdAsc(java.util.Collection<Long> bookingIds);
    boolean existsByBooking_IdAndStatus(Long bookingId, com.flightplatform.backend.entity.PaymentStatus status);
    Optional<Payment> findByTransactionReference(String transactionReference);

    @Query("select p.currency as currency, sum(p.amount) as total from Payment p "
            + "where p.status = com.flightplatform.backend.entity.PaymentStatus.COMPLETED "
            + "group by p.currency order by p.currency")
    List<CurrencyRevenue> completedRevenueByCurrency();

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select p from Payment p where p.id = :id")
    Optional<Payment> findByIdForUpdate(@Param("id") Long id);
}
