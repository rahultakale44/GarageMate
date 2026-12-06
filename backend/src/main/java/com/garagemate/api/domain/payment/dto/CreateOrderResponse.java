package com.garagemate.api.domain.payment.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import lombok.Builder;
import lombok.Getter;

/**
 * Response for create-booking-order and create-final-order.
 * Mirrors original Node.js response:
 *   { orderId, amount, currency, paymentId, isDemoMode? }
 * amount is in paise (the Razorpay order amount).
 */
@Getter
@Builder
@JsonInclude(JsonInclude.Include.NON_NULL)
public class CreateOrderResponse {
    private final String  orderId;
    private final long    amount;      // in paise
    private final String  currency;
    private final String  paymentId;   // DB Payment ID as string
    private final Boolean isDemoMode;
}
