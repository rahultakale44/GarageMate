package com.garagemate.api.domain.subscription.dto;

import com.garagemate.api.domain.subscription.BillingCycle;
import com.garagemate.api.domain.subscription.SubscriptionPlan;
import jakarta.validation.constraints.NotNull;

/**
 * POST /api/subscriptions/create-order
 * Body: { plan, billingInterval, garageId? }
 * Mirrors original: { plan, billingInterval, garageId }
 */
public record CreateOrderRequest(

        @NotNull(message = "plan is required")
        SubscriptionPlan plan,

        @NotNull(message = "billingInterval is required")
        BillingCycle billingInterval,

        /** Required when userRole is GARAGE_OWNER */
        String garageId
) {}
