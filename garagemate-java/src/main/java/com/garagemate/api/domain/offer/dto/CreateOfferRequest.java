package com.garagemate.api.domain.offer.dto;

import jakarta.validation.constraints.*;

/**
 * POST /api/offers/request/{requestId}
 *
 * Frontend (SubmitOfferModal) sends:
 *   { estimatedArrivalMinutes: number, visitFee: number, message?: string }
 *
 * Mirrors createOfferSchema (Zod):
 *   estimatedArrivalMinutes: 5–180
 *   visitFee: >= 0
 *   message: <= 500 chars, optional
 */
public record CreateOfferRequest(

        @NotNull(message = "estimatedArrivalMinutes is required")
        @Min(value = 5,  message = "ETA must be at least 5 minutes")
        @Max(value = 180, message = "ETA cannot exceed 180 minutes")
        Integer estimatedArrivalMinutes,

        @NotNull(message = "visitFee is required")
        @DecimalMin(value = "0", message = "Visit fee cannot be negative")
        java.math.BigDecimal visitFee,

        @Size(max = 500, message = "Message cannot exceed 500 characters")
        String message
) {}
