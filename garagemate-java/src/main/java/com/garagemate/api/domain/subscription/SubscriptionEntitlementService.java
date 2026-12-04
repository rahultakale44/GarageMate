package com.garagemate.api.domain.subscription;

import com.garagemate.api.domain.user.UserRole;
import com.garagemate.api.exception.ApiException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Optional;

/**
 * SubscriptionEntitlementService — mirrors TypeScript checkSubscription.ts middleware.
 *
 * Methods:
 *   requireProSubscription(userId)       — any pro plan required
 *   requirePlan(userId, plan)            — exact plan required
 *   requireAnyOfPlans(userId, plans)     — one of the specified plans required
 *   requirePartnerSubscription(userId)   — PARTNER_PRO or PARTNER_BUSINESS (GARAGE_OWNER only)
 *   requireDriverProSubscription(userId) — DRIVER_PRO (USER only)
 *   getActiveSubscription(userId)        — soft check, returns Optional
 *   isProUser(userId)                    — boolean helper
 *
 * All "require" methods throw ApiException (403) if check fails.
 * Checks BOTH status == ACTIVE AND currentPeriodEnd has not passed.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class SubscriptionEntitlementService {

    private final SubscriptionRepository subscriptionRepository;

    /**
     * Throws 403 unless the user has an active pro subscription (any plan).
     */
    @Transactional(readOnly = true)
    public Subscription requireProSubscription(Long userId) {
        Subscription sub = getActiveSubscription(userId)
                .orElseThrow(() -> ApiException.forbidden(
                        "This feature requires a Pro subscription. Please upgrade your account."));

        if (!SubscriptionPlanConfig.PRO_PLANS.contains(sub.getPlan())) {
            throw ApiException.forbidden(
                    "This feature requires a Pro subscription. Please upgrade your account.");
        }
        return sub;
    }

    /**
     * Throws 403 unless the user has an exact active plan.
     */
    @Transactional(readOnly = true)
    public Subscription requirePlan(Long userId, SubscriptionPlan requiredPlan) {
        Subscription sub = getActiveSubscription(userId)
                .orElseThrow(() -> ApiException.forbidden(
                        "This feature requires " + requiredPlan + " subscription."));

        if (sub.getPlan() != requiredPlan) {
            throw ApiException.forbidden(
                    "This feature requires " + requiredPlan + " subscription.");
        }
        return sub;
    }

    /**
     * Throws 403 unless the user has one of the specified active plans.
     */
    @Transactional(readOnly = true)
    public Subscription requireAnyOfPlans(Long userId, List<SubscriptionPlan> allowedPlans) {
        Subscription sub = getActiveSubscription(userId)
                .orElseThrow(() -> ApiException.forbidden(
                        "This feature requires one of: " + allowedPlans));

        if (!allowedPlans.contains(sub.getPlan())) {
            throw ApiException.forbidden(
                    "This feature requires one of: " + allowedPlans);
        }
        return sub;
    }

    /**
     * Throws 403 unless GARAGE_OWNER with PARTNER_PRO or PARTNER_BUSINESS.
     * Mirrors requirePartnerSubscription middleware.
     */
    @Transactional(readOnly = true)
    public Subscription requirePartnerSubscription(Long userId, UserRole role) {
        if (role != UserRole.GARAGE_OWNER) {
            throw ApiException.forbidden("This feature is only available for garage owners.");
        }
        Subscription sub = getActiveSubscription(userId)
                .orElseThrow(() -> ApiException.forbidden(
                        "This feature requires a Partner Pro or Business subscription."));

        if (!SubscriptionPlanConfig.PARTNER_PLANS.contains(sub.getPlan())) {
            throw ApiException.forbidden(
                    "This feature requires a Partner Pro or Business subscription.");
        }
        return sub;
    }

    /**
     * Throws 403 unless USER with active DRIVER_PRO.
     * Mirrors requireDriverProSubscription middleware.
     */
    @Transactional(readOnly = true)
    public Subscription requireDriverProSubscription(Long userId, UserRole role) {
        if (role != UserRole.USER) {
            throw ApiException.forbidden("This feature is only available for drivers.");
        }
        Subscription sub = subscriptionRepository
                .findFirstByUserIdAndStatusOrderByCreatedAtDesc(userId, SubscriptionStatus.ACTIVE)
                .orElseThrow(() -> ApiException.forbidden(
                        "This feature requires Driver Pro subscription."));

        if (sub.getPlan() != SubscriptionPlan.DRIVER_PRO) {
            throw ApiException.forbidden("This feature requires Driver Pro subscription.");
        }
        if (!sub.isActive()) {
            throw ApiException.forbidden(
                    "Your Driver Pro subscription has expired. Please renew.");
        }
        return sub;
    }

    /**
     * Soft check — returns most-recent ACTIVE subscription if any.
     * Both status == ACTIVE and expiresAt not passed must hold.
     * Never throws.
     */
    @Transactional(readOnly = true)
    public Optional<Subscription> getActiveSubscription(Long userId) {
        return subscriptionRepository
                .findFirstByUserIdAndStatusOrderByCreatedAtDesc(userId, SubscriptionStatus.ACTIVE)
                .filter(Subscription::isActive);
    }

    /**
     * Returns true if the user has any active pro plan.
     */
    @Transactional(readOnly = true)
    public boolean isProUser(Long userId) {
        return getActiveSubscription(userId)
                .map(s -> SubscriptionPlanConfig.PRO_PLANS.contains(s.getPlan()))
                .orElse(false);
    }
}
