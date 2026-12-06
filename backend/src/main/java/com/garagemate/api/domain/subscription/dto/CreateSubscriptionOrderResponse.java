package com.garagemate.api.domain.subscription.dto;

import lombok.Builder;
import lombok.Getter;

/**
 * POST /api/subscriptions/create-order response.
 * Mirrors original: { orderId, amount, currency, subscriptionId }
 */
@Getter
@Builder
public class CreateSubscriptionOrderResponse {
    private final String orderId;
    private final long   amount;         // in paise
    private final String currency;
    private final String subscriptionId; // DB subscription ID as String
}
