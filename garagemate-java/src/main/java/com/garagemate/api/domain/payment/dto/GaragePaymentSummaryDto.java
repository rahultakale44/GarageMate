package com.garagemate.api.domain.payment.dto;

import lombok.Builder;
import lombok.Getter;

import java.math.BigDecimal;
import java.util.List;

/**
 * Response for GET /api/payments/garage.
 * Mirrors original: { payments[], totalEarnings }
 */
@Getter
@Builder
public class GaragePaymentSummaryDto {
    private final List<PaymentDto> payments;
    private final BigDecimal       totalEarnings;
}
