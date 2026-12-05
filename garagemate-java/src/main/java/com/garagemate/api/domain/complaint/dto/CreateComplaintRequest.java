package com.garagemate.api.domain.complaint.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

/**
 * POST /api/complaints
 * Mirrors original required fields: requestId, category, description.
 */
public record CreateComplaintRequest(

        @NotNull(message = "requestId is required")
        Long requestId,

        @NotBlank(message = "category is required")
        String category,

        @NotBlank(message = "description is required")
        String description
) {}
