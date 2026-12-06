package com.garagemate.api.domain.subscription;

import com.garagemate.api.domain.user.UserRole;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

@Repository
public interface SubscriptionRepository extends JpaRepository<Subscription, Long> {

    /** Active/pending subscriptions for a user (most-recent first) */
    Optional<Subscription> findFirstByUserIdAndStatusOrderByCreatedAtDesc(
            Long userId, SubscriptionStatus status);

    /** Any "blocking" active subscription (ACTIVE, PAST_DUE, or PENDING) */
    @Query("SELECT s FROM Subscription s WHERE s.user.id = :userId " +
           "AND s.status IN ('ACTIVE', 'PAST_DUE', 'PENDING') " +
           "ORDER BY s.createdAt DESC")
    List<Subscription> findActiveOrPendingByUserId(@Param("userId") Long userId);

    /** Most-recent non-terminal subscription for a user (ACTIVE/PAST_DUE/PENDING) */
    @Query("SELECT s FROM Subscription s WHERE s.user.id = :userId " +
           "AND s.status IN ('ACTIVE', 'PAST_DUE', 'PENDING') " +
           "ORDER BY s.createdAt DESC")
    Optional<Subscription> findFirstActiveByUserId(@Param("userId") Long userId);

    /** All subscriptions for a user, newest first (history) */
    List<Subscription> findByUserIdOrderByCreatedAtDesc(Long userId);

    /** Count active subscriptions by plan — for admin analytics */
    long countByPlanAndStatus(SubscriptionPlan plan, SubscriptionStatus status);

    /**
     * Admin: paginated list with optional status / plan / userRole filters.
     * All three parameters are nullable — a null value means "no filter on that column".
     * Filters are applied before pagination so totalElements is always accurate.
     */
    @Query("SELECT s FROM Subscription s WHERE " +
           "(:status IS NULL   OR s.status   = :status)   AND " +
           "(:plan   IS NULL   OR s.plan     = :plan)     AND " +
           "(:role   IS NULL   OR s.userRole = :role) " +
           "ORDER BY s.createdAt DESC")
    Page<Subscription> findAllFiltered(
            @Param("status") SubscriptionStatus status,
            @Param("plan")   SubscriptionPlan   plan,
            @Param("role")   UserRole           role,
            Pageable pageable);

    /** Find expired subscriptions that haven't been updated yet (for scheduler) */
    @Query("SELECT s FROM Subscription s WHERE s.status = 'ACTIVE' AND s.expiresAt < :now")
    List<Subscription> findExpiredActive(@Param("now") LocalDateTime now);

    /** Find subscriptions that should be cancelled at period end (for scheduler) */
    @Query("SELECT s FROM Subscription s WHERE s.cancelAtPeriodEnd = true " +
           "AND s.status = 'ACTIVE' AND s.expiresAt < :now")
    List<Subscription> findCancelAtPeriodEndExpired(@Param("now") LocalDateTime now);

    /** Find by ID and userId (ownership check) */
    Optional<Subscription> findByIdAndUserId(Long id, Long userId);

    /** Find PENDING subscription with a specific Razorpay order ID */
    Optional<Subscription> findByRazorpayOrderIdAndStatus(
            String razorpayOrderId, SubscriptionStatus status);

    /** Admin stats: count by status */
    @Query("SELECT s.status, COUNT(s), SUM(s.amount) FROM Subscription s GROUP BY s.status")
    List<Object[]> countAndRevenueByStatus();

    /** Admin stats: count active by plan */
    @Query("SELECT s.plan, COUNT(s) FROM Subscription s WHERE s.status = 'ACTIVE' GROUP BY s.plan")
    List<Object[]> countActiveByPlan();
}
