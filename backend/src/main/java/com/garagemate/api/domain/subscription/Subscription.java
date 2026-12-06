package com.garagemate.api.domain.subscription;

import com.garagemate.api.domain.garage.Garage;
import com.garagemate.api.domain.user.User;
import com.garagemate.api.domain.user.UserRole;
import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * Subscription entity — mirrors the original Mongoose Subscription schema exactly.
 *
 * Fields (all from original):
 *   userId (FK), garageId (optional FK — GARAGE_OWNER only), userRole
 *   plan, status, billingCycle (MONTHLY/ANNUAL)
 *   amount (server-authoritative INR), startDate
 *   currentPeriodStart, currentPeriodEnd (= expiresAt)
 *   cancelAtPeriodEnd, cancelledAt
 *   razorpayOrderId, razorpayPaymentId (separate columns — cleaner than metadata JSON)
 *
 * Column mapping from previous Java scaffold:
 *   startsAt   → now ALSO serves as currentPeriodStart (renamed, same column kept as starts_at)
 *   expiresAt  → serves as currentPeriodEnd (renamed, same column kept as expires_at)
 *
 * isActive() checks both status AND period expiry as a convenience guard.
 */
@Entity
@Table(name = "subscriptions", indexes = {
        @Index(name = "idx_sub_user_id",    columnList = "user_id"),
        @Index(name = "idx_sub_garage_id",  columnList = "garage_id"),
        @Index(name = "idx_sub_status",     columnList = "status"),
        @Index(name = "idx_sub_plan",       columnList = "plan"),
        @Index(name = "idx_sub_period_end", columnList = "expires_at")
})
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class Subscription {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "user_id", nullable = false)
    private User user;

    /** Only populated for GARAGE_OWNER subscriptions */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "garage_id")
    private Garage garage;

    /** USER or GARAGE_OWNER — stored to avoid joining User for role checks */
    @Enumerated(EnumType.STRING)
    @Column(name = "user_role", nullable = false, length = 20)
    private UserRole userRole;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 30)
    private SubscriptionPlan plan;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private SubscriptionStatus status = SubscriptionStatus.PENDING;

    @Enumerated(EnumType.STRING)
    @Column(name = "billing_cycle", nullable = false, length = 10)
    private BillingCycle billingCycle;

    /**
     * Amount paid in INR — server-side only, never trusted from frontend.
     * Using BigDecimal for monetary precision.
     */
    @Column(nullable = false, precision = 10, scale = 2)
    private BigDecimal amount;

    /** When the subscription first became active */
    @Column(name = "start_date")
    private LocalDateTime startDate;

    /** Start of the current billing period (= same as startDate for new subs) */
    @Column(name = "starts_at")
    private LocalDateTime startsAt;

    /** End of the current billing period — expiry check uses this */
    @Column(name = "expires_at")
    private LocalDateTime expiresAt;

    /** If true: will not renew at period end (stays ACTIVE until expiresAt, then CANCELLED) */
    @Column(name = "cancel_at_period_end", nullable = false)
    @Builder.Default
    private boolean cancelAtPeriodEnd = false;

    /** When the user requested cancellation (may be before expiresAt) */
    @Column(name = "cancelled_at")
    private LocalDateTime cancelledAt;

    /** Razorpay order ID created during create-order step */
    @Column(name = "razorpay_order_id", length = 100)
    private String razorpayOrderId;

    /** Razorpay payment ID — set after successful verification */
    @Column(name = "razorpay_payment_id", length = 100)
    private String razorpayPaymentId;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at")
    private LocalDateTime updatedAt;

    /**
     * True if status is ACTIVE and the period has not expired.
     * Used by entitlement checks as an extra safety guard.
     */
    public boolean isActive() {
        return status == SubscriptionStatus.ACTIVE
                && (expiresAt == null || LocalDateTime.now().isBefore(expiresAt));
    }
}
