package com.garagemate.api.domain.subscription.dto;

import jakarta.validation.constraints.NotBlank;

/**
 * POST /api/subscriptions/verify-payment
 * Body: { orderId, paymentId, signature, subscriptionId }
 * Mirrors original field names exactly.
 */
public record VerifySubscriptionPaymentRequest(

        @NotBlank(message = "orderId is required")
        String orderId,

        @NotBlank(message = "paymentId is required")
        String paymentId,

        @NotBlank(message = "signature is required")
        String signature,

        @NotBlank(message = "subscriptionId is required")
        String subscriptionId
) {}
