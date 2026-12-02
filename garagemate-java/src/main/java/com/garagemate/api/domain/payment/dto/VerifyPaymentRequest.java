package com.garagemate.api.domain.payment.dto;

import jakarta.validation.constraints.NotBlank;

/**
 * POST /api/payments/verify
 * Body: { orderId, paymentId, signature, paymentDbId }
 * orderId and paymentId come from Razorpay Checkout callback.
 * paymentDbId is the database Payment ID returned by create-booking-order.
 */
public record VerifyPaymentRequest(
        @NotBlank(message = "orderId is required")
        String orderId,

        @NotBlank(message = "paymentId is required")
        String paymentId,

        @NotBlank(message = "signature is required")
        String signature,

        @NotBlank(message = "paymentDbId is required")
        String paymentDbId
) {}
