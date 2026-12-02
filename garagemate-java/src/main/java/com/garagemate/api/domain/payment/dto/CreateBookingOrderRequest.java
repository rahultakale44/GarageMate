package com.garagemate.api.domain.payment.dto;

import jakarta.validation.constraints.NotBlank;

/** POST /api/payments/create-booking-order — body: { requestId } */
public record CreateBookingOrderRequest(
        @NotBlank(message = "requestId is required")
        String requestId
) {}
