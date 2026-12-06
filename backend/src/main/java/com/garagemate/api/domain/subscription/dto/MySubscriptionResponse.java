package com.garagemate.api.domain.subscription.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.garagemate.api.domain.subscription.SubscriptionPlan;
import com.garagemate.api.domain.subscription.SubscriptionStatus;
import lombok.Builder;
import lombok.Getter;

/**
 * GET /api/subscriptions/my response.
 * Mirrors original exactly:
 *   { subscription: Subscription | null, plan, status, isFree }
 *
 * isFree uses Boolean (wrapper) so @JsonInclude(NON_NULL) never drops it.
 */
@Getter
@Builder
public class MySubscriptionResponse {
    private final SubscriptionDto subscription;   // null for free users
    private final SubscriptionPlan plan;
    private final SubscriptionStatus status;
    private final Boolean isFree;
}
