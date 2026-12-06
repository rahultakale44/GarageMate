package com.garagemate.api.domain.subscription;

/**
 * Subscription lifecycle statuses — mirrors original TypeScript SubscriptionStatus exactly.
 * ACTIVE → PAST_DUE | CANCELLED | EXPIRED
 * PENDING → ACTIVE (after verified payment)
 */
public enum SubscriptionStatus {
    ACTIVE,
    PAST_DUE,
    CANCELLED,
    EXPIRED,
    PENDING
}
