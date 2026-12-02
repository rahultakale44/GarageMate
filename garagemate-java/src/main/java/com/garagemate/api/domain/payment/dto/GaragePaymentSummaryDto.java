package com.garagemate.api.domain.payment.dto;

import lombok.Builder;
import lombok.Getter;

import java.math.BigDecimal;
import java.util.List;

/**
 * Response for GET /api/payments/garage.
 * Mirrors original: { payments[], totalEarnings }
 *
 * IMPROVEMENT OVER ORIGINAL:
 * The original MERN included DEMO_PAID in totalEarnings, which could mislead
 * garage owners about actual collected revenue.
 * We preserve the original totalEarnings (SUCCESS + DEMO_PAID) for API compat,
 * and add realEarnings (SUCCESS only) so the frontend can distinguish real revenue.
 */
@Getter
@Builder
public class GaragePaymentSummaryDto {
    private final List<PaymentDto> payments;

    /** Sum of SUCCESS + DEMO_PAID — matches original MERN contract */
    private final BigDecimal totalEarnings;

    /** Sum of SUCCESS only — actual collected revenue, not including demo */
    private final BigDecimal realEarnings;
}
