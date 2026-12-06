package com.garagemate.api.admin.dto;

import jakarta.validation.constraints.NotBlank;

/** PATCH /api/admin/complaints/:id/resolve */
public record ResolveComplaintRequest(
        @NotBlank(message = "resolution is required")
        String resolution,
        String adminNotes
) {}
