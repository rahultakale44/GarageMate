package com.garagemate.api.domain.payment.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.garagemate.api.domain.payment.Payment;
import com.garagemate.api.domain.payment.PaymentStatus;
import com.garagemate.api.domain.payment.PaymentType;
import lombok.Builder;
import lombok.Getter;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * Payment response DTO.
 * _id serialized as String (BIGINT → String) to match MongoDB ObjectId convention.
 * Nested requestId and garageId also as Strings.
 */
@Getter
@Builder
@JsonInclude(JsonInclude.Include.NON_NULL)
public class PaymentDto {

    private final String       _id;
    private final String       userId;
    private final RequestRef   requestId;
    private final GarageRef    garageId;
    private final PaymentType  type;
    private final BigDecimal   amount;
    private final String       razorpayOrderId;
    private final String       razorpayPaymentId;
    private final PaymentStatus status;
    private final String       failureReason;
    private final String       refundId;
    private final BigDecimal   refundAmount;
    private final LocalDateTime createdAt;
    private final LocalDateTime updatedAt;

    /** Partial request ref — mirrors .populate('requestId', 'issueCategory address createdAt') */
    @Getter @Builder @JsonInclude(JsonInclude.Include.NON_NULL)
    public static class RequestRef {
        private final String _id;
        private final String issueCategory;
        private final String address;
        private final LocalDateTime createdAt;
    }

    /** Partial garage ref — mirrors .populate('garageId', 'name') */
    @Getter @Builder @JsonInclude(JsonInclude.Include.NON_NULL)
    public static class GarageRef {
        private final String _id;
        private final String name;
    }

    public static PaymentDto from(Payment p) {
        RequestRef reqRef = null;
        if (p.getRequest() != null) {
            var r = p.getRequest();
            reqRef = RequestRef.builder()
                    ._id(r.getId().toString())
                    .issueCategory(r.getIssueCategory() != null
                            ? r.getIssueCategory().name() : null)
                    .address(r.getAddress())
                    .createdAt(r.getCreatedAt())
                    .build();
        }

        GarageRef garageRef = null;
        if (p.getGarage() != null) {
            garageRef = GarageRef.builder()
                    ._id(p.getGarage().getId().toString())
                    .name(p.getGarage().getName())
                    .build();
        }

        return PaymentDto.builder()
                ._id(p.getId().toString())
                .userId(p.getUser() != null ? p.getUser().getId().toString() : null)
                .requestId(reqRef)
                .garageId(garageRef)
                .type(p.getType())
                .amount(p.getAmount())
                .razorpayOrderId(p.getRazorpayOrderId())
                .razorpayPaymentId(p.getRazorpayPaymentId())
                .status(p.getStatus())
                .failureReason(p.getFailureReason())
                .refundId(p.getRefundId())
                .refundAmount(p.getRefundAmount())
                .createdAt(p.getCreatedAt())
                .updatedAt(p.getUpdatedAt())
                .build();
    }
}
