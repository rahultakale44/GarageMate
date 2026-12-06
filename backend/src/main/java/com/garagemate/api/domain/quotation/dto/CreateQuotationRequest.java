package com.garagemate.api.domain.quotation.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.math.BigDecimal;
import java.util.List;

/**
 * POST /api/quotations — mirrors createQuotationSchema (Zod):
 *   requestId: required
 *   inspectionNotes: min 10
 *   labourCharge: >= 0
 *   visitingCharge: >= 0
 *   parts: [{name: min 1, quantity: min 1, price: >= 0}]
 *   tax: >= 0, optional
 *   discount: >= 0, optional
 *   estimatedRepairTime: min 1 char
 *   terms: optional
 *   validUntil: optional ISO date string
 */
public record CreateQuotationRequest(

        @NotBlank(message = "requestId is required")
        String requestId,

        @NotBlank(message = "Please provide inspection notes (min 10 chars)")
        @Size(min = 10, message = "Please provide inspection notes")
        String inspectionNotes,

        @NotNull(message = "labourCharge is required")
        @DecimalMin(value = "0", message = "Labour charge must be positive")
        BigDecimal labourCharge,

        @NotNull(message = "visitingCharge is required")
        @DecimalMin(value = "0", message = "Visiting charge must be positive")
        BigDecimal visitingCharge,

        @Valid
        List<PartEntry> parts,

        @DecimalMin(value = "0", message = "Tax must be positive")
        BigDecimal tax,

        @DecimalMin(value = "0", message = "Discount must be positive")
        BigDecimal discount,

        @NotBlank(message = "Estimated repair time is required")
        String estimatedRepairTime,

        String terms,

        String validUntil
) {
    public record PartEntry(
            @NotBlank(message = "Part name is required")
            String name,

            @NotNull(message = "Quantity is required")
            @Min(value = 1, message = "Quantity must be at least 1")
            Integer quantity,

            @NotNull(message = "Price is required")
            @DecimalMin(value = "0", message = "Price must be positive")
            BigDecimal price
    ) {}
}
