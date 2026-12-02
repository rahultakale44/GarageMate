package com.garagemate.api.domain.payment.dto;

import jakarta.validation.constraints.NotBlank;

/** POST /api/payments/demo/confirm — body: { paymentDbId } */
public record ConfirmDemoRequest(
        @NotBlank(message = "paymentDbId is required")
        String paymentDbId
) {}
