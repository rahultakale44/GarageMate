package com.garagemate.api.domain.review.dto;

import jakarta.validation.constraints.NotBlank;

/** POST /api/reviews/:id/respond — body: { response } */
public record RespondToReviewRequest(
        @NotBlank(message = "Response cannot be empty")
        String response
) {}
