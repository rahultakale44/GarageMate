package com.garagemate.api.domain.subscription;

/**
 * Billing interval — mirrors original TypeScript BillingInterval enum exactly.
 * Values: MONTHLY, ANNUAL (NOT "YEARLY" — preserved for API compatibility).
 */
public enum BillingCycle {
    MONTHLY,
    ANNUAL
}
