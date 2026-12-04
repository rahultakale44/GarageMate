package com.garagemate.api.domain.subscription.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.garagemate.api.domain.subscription.*;
import lombok.Builder;
import lombok.Getter;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * Full Subscription response DTO.
 * _id serialized as String (matches MongoDB ObjectId convention used by frontend).
 * Nested userId and garageId also as String references.
 */
@Getter
@Builder
@JsonInclude(JsonInclude.Include.NON_NULL)
public class SubscriptionDto {

    private final String _id;
    private final UserRef userId;
    private final GarageRef garageId;
    private final String userRole;
    private final SubscriptionPlan plan;
    private final SubscriptionStatus status;
    private final BillingCycle billingInterval;   // matches MERN field name
    private final BigDecimal amount;
    private final LocalDateTime startDate;
    private final LocalDateTime currentPeriodStart;
    private final LocalDateTime currentPeriodEnd;
    private final boolean cancelAtPeriodEnd;
    private final LocalDateTime cancelledAt;
    private final String razorpayOrderId;
    private final String razorpayPaymentId;
    private final LocalDateTime createdAt;
    private final LocalDateTime updatedAt;

    @Getter @Builder @JsonInclude(JsonInclude.Include.NON_NULL)
    public static class UserRef {
        private final String _id;
        private final String name;
        private final String email;
    }

    @Getter @Builder @JsonInclude(JsonInclude.Include.NON_NULL)
    public static class GarageRef {
        private final String _id;
        private final String name;
    }

    public static SubscriptionDto from(Subscription s) {
        return from(s, false);
    }

    /** @param populated true → include userId.name/email and garageId.name */
    public static SubscriptionDto from(Subscription s, boolean populated) {
        UserRef userRef = null;
        if (s.getUser() != null) {
            var u = s.getUser();
            userRef = populated
                    ? UserRef.builder()._id(u.getId().toString())
                        .name(u.getName()).email(u.getEmail()).build()
                    : UserRef.builder()._id(u.getId().toString()).build();
        }

        GarageRef garageRef = null;
        if (s.getGarage() != null) {
            var g = s.getGarage();
            garageRef = populated
                    ? GarageRef.builder()._id(g.getId().toString()).name(g.getName()).build()
                    : GarageRef.builder()._id(g.getId().toString()).build();
        }

        return SubscriptionDto.builder()
                ._id(s.getId().toString())
                .userId(userRef)
                .garageId(garageRef)
                .userRole(s.getUserRole() != null ? s.getUserRole().name() : null)
                .plan(s.getPlan())
                .status(s.getStatus())
                .billingInterval(s.getBillingCycle())
                .amount(s.getAmount())
                .startDate(s.getStartDate())
                .currentPeriodStart(s.getStartsAt())
                .currentPeriodEnd(s.getExpiresAt())
                .cancelAtPeriodEnd(s.isCancelAtPeriodEnd())
                .cancelledAt(s.getCancelledAt())
                .razorpayOrderId(s.getRazorpayOrderId())
                .razorpayPaymentId(s.getRazorpayPaymentId())
                .createdAt(s.getCreatedAt())
                .updatedAt(s.getUpdatedAt())
                .build();
    }
}
