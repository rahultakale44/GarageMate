package com.garagemate.api.domain.subscription;

import com.garagemate.api.common.AppConstants;
import com.garagemate.api.domain.user.UserRole;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

/**
 * Authoritative plan configuration — mirrors TypeScript subscriptionPlans.ts.
 *
 * Rules:
 * - Prices come ONLY from AppConstants. Never from the request body.
 * - Purchasable plans: DRIVER_PRO (USER), PARTNER_PRO + PARTNER_BUSINESS (GARAGE_OWNER).
 * - Free plans are defaults, not purchasable.
 */
public final class SubscriptionPlanConfig {

    private SubscriptionPlanConfig() {}

    public record PlanInfo(
            SubscriptionPlan id,
            String name,
            UserRole role,
            int monthlyPriceInr,
            int annualPriceInr,
            List<String> features,
            boolean purchasable
    ) {}

    private static final Map<SubscriptionPlan, PlanInfo> PLANS = Map.of(

        SubscriptionPlan.DRIVER_FREE, new PlanInfo(
            SubscriptionPlan.DRIVER_FREE, "Free", UserRole.USER,
            AppConstants.DRIVER_FREE_MONTHLY, AppConstants.DRIVER_FREE_YEARLY,
            List.of("Emergency assistance requests", "Find nearby garages",
                    "Basic vehicle management"),
            false
        ),

        SubscriptionPlan.DRIVER_PRO, new PlanInfo(
            SubscriptionPlan.DRIVER_PRO, "Driver Pro", UserRole.USER,
            AppConstants.DRIVER_PRO_MONTHLY, AppConstants.DRIVER_PRO_YEARLY,
            List.of("All Free features", "Complete service history",
                    "Maintenance reminders", "Family vehicle management",
                    "Member discounts", "Priority support"),
            true
        ),

        SubscriptionPlan.PARTNER_FREE, new PlanInfo(
            SubscriptionPlan.PARTNER_FREE, "Free Partner", UserRole.GARAGE_OWNER,
            AppConstants.PARTNER_FREE_MONTHLY, AppConstants.PARTNER_FREE_YEARLY,
            List.of("Basic garage profile", "Garage discovery listing",
                    "Receive service requests"),
            false
        ),

        SubscriptionPlan.PARTNER_PRO, new PlanInfo(
            SubscriptionPlan.PARTNER_PRO, "Partner Pro", UserRole.GARAGE_OWNER,
            AppConstants.PARTNER_PRO_MONTHLY, AppConstants.PARTNER_PRO_YEARLY,
            List.of("All Free features", "Enhanced garage profile",
                    "Business analytics", "Promotional tools", "Priority support"),
            true
        ),

        SubscriptionPlan.PARTNER_BUSINESS, new PlanInfo(
            SubscriptionPlan.PARTNER_BUSINESS, "Partner Business", UserRole.GARAGE_OWNER,
            AppConstants.PARTNER_BUSINESS_MONTHLY, AppConstants.PARTNER_BUSINESS_YEARLY,
            List.of("All Pro features", "Advanced analytics",
                    "Multi-location management", "Unlimited staff accounts",
                    "Dedicated account manager"),
            true
        )
    );

    /** All purchasable plans for a given role */
    public static List<PlanInfo> purchasablePlansForRole(UserRole role) {
        return PLANS.values().stream()
                .filter(p -> p.purchasable() && p.role() == role)
                .toList();
    }

    /** Whether a user role may purchase the plan */
    public static boolean canPurchase(SubscriptionPlan plan, UserRole role) {
        PlanInfo info = PLANS.get(plan);
        return info != null && info.purchasable() && info.role() == role;
    }

    /**
     * Server-authoritative price in INR for the given plan + billing cycle.
     * Throws if plan or cycle is invalid.
     */
    public static BigDecimal getPrice(SubscriptionPlan plan, BillingCycle cycle) {
        PlanInfo info = PLANS.get(plan);
        if (info == null) throw new IllegalArgumentException("Unknown plan: " + plan);
        int paise = (cycle == BillingCycle.MONTHLY) ? info.monthlyPriceInr() : info.annualPriceInr();
        return BigDecimal.valueOf(paise);
    }

    /**
     * Price converted to paise (multiply by 100) for Razorpay.
     * Uses intValueExact — throws ArithmeticException if fractional (all current prices are whole INR).
     */
    public static int getPriceInPaise(SubscriptionPlan plan, BillingCycle cycle) {
        return getPrice(plan, cycle).multiply(BigDecimal.valueOf(100)).intValueExact();
    }

    /**
     * Calculates the period-end date from a start date and billing cycle.
     * MONTHLY → +1 month; ANNUAL → +1 year
     */
    public static LocalDateTime periodEnd(LocalDateTime start, BillingCycle cycle) {
        return (cycle == BillingCycle.MONTHLY)
                ? start.plusMonths(1)
                : start.plusYears(1);
    }

    public static List<PlanInfo> allPlans() {
        return List.copyOf(PLANS.values());
    }

    public static PlanInfo get(SubscriptionPlan plan) {
        return PLANS.get(plan);
    }

    /** Free plan for the given role */
    public static SubscriptionPlan freePlanFor(UserRole role) {
        return role == UserRole.USER ? SubscriptionPlan.DRIVER_FREE : SubscriptionPlan.PARTNER_FREE;
    }

    /** Pro plans — any of these gives premium access */
    public static final List<SubscriptionPlan> PRO_PLANS = Arrays.asList(
            SubscriptionPlan.DRIVER_PRO,
            SubscriptionPlan.PARTNER_PRO,
            SubscriptionPlan.PARTNER_BUSINESS
    );

    public static final List<SubscriptionPlan> PARTNER_PLANS = Arrays.asList(
            SubscriptionPlan.PARTNER_PRO,
            SubscriptionPlan.PARTNER_BUSINESS
    );
}
