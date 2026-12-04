package com.garagemate.api.domain.review.dto;

import jakarta.validation.constraints.*;

/**
 * POST /api/reviews — mirrors original required fields exactly.
 * requestId, rating, serviceQuality, responseTime, priceFairness all required.
 * reviewMessage is optional.
 */
public record CreateReviewRequest(

        @NotNull(message = "requestId is required")
        Long requestId,

        @NotNull(message = "rating is required")
        @Min(value = 1, message = "rating must be between 1 and 5")
        @Max(value = 5, message = "rating must be between 1 and 5")
        Integer rating,

        /** Optional free-text review */
        String reviewMessage,

        @NotNull(message = "serviceQuality is required")
        @Min(value = 1, message = "serviceQuality must be between 1 and 5")
        @Max(value = 5, message = "serviceQuality must be between 1 and 5")
        Integer serviceQuality,

        @NotNull(message = "responseTime is required")
        @Min(value = 1, message = "responseTime must be between 1 and 5")
        @Max(value = 5, message = "responseTime must be between 1 and 5")
        Integer responseTime,

        @NotNull(message = "priceFairness is required")
        @Min(value = 1, message = "priceFairness must be between 1 and 5")
        @Max(value = 5, message = "priceFairness must be between 1 and 5")
        Integer priceFairness
) {}
