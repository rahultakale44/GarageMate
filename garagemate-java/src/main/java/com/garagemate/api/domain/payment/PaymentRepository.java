package com.garagemate.api.domain.payment;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

@Repository
public interface PaymentRepository extends JpaRepository<Payment, Long> {

    List<Payment> findByUserIdOrderByCreatedAtDesc(Long userId);

    List<Payment> findByGarageIdAndStatusOrderByCreatedAtDesc(Long garageId, PaymentStatus status);

    /** Garage payment history — multiple statuses (SUCCESS + DEMO_PAID for earnings) */
    List<Payment> findByGarageIdAndStatusInOrderByCreatedAtDesc(
            Long garageId, List<PaymentStatus> statuses);

    /**
     * Finds an active (non-failed, non-terminal) payment for a request+type.
     * Used to implement retry: returns CREATED/PENDING/SUCCESS payments.
     * FAILED payments are excluded so the user can legitimately retry.
     */
    @org.springframework.data.jpa.repository.Query(
        "SELECT p FROM Payment p WHERE p.request.id = :requestId " +
        "AND p.type = :type " +
        "AND p.status IN ('CREATED','PENDING','SUCCESS','DEMO_PAID') " +
        "ORDER BY p.createdAt DESC")
    java.util.Optional<Payment> findActiveByRequestIdAndType(
            Long requestId, PaymentType type);

    Optional<Payment> findByRazorpayOrderId(String razorpayOrderId);
    Optional<Payment> findByRazorpayPaymentId(String razorpayPaymentId);

    boolean existsByRequestIdAndTypeAndStatusIn(
            Long requestId, PaymentType type, List<PaymentStatus> statuses);

    Optional<Payment> findByIdAndUserId(Long id, Long userId);

    Page<Payment> findAllByOrderByCreatedAtDesc(Pageable pageable);

    @Query("SELECT COALESCE(SUM(p.amount), 0) FROM Payment p WHERE p.status = 'SUCCESS'")
    BigDecimal sumSuccessfulPayments();
}
