package com.garagemate.api.domain.quotation.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * POST /api/quotations/:id/reject — body: { reason }
 * Mirrors: rejectQuotationSchema — reason min 10 chars.
 */
public record RejectQuotationRequest(
        @NotBlank(message = "Please provide a reason for rejection")
        @Size(min = 10, message = "Please provide a reason for rejection")
        String reason
) {}
