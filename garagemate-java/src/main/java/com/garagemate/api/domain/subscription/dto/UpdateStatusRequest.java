package com.garagemate.api.domain.subscription.dto;

import com.garagemate.api.domain.subscription.SubscriptionStatus;
import jakarta.validation.constraints.NotNull;

/** PATCH /api/subscriptions/:id/status body */
public record UpdateStatusRequest(
        @NotNull(message = "status is required")
        SubscriptionStatus status
) {}
