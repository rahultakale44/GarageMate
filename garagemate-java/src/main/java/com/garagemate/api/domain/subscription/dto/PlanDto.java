package com.garagemate.api.domain.subscription.dto;

import com.garagemate.api.domain.subscription.SubscriptionPlan;
import com.garagemate.api.domain.subscription.SubscriptionPlanConfig;

import java.util.List;

/**
 * Response for GET /api/subscriptions/plans
 * Mirrors original: { id, name, pricing: {monthly, annual}, features }
 */
public record PlanDto(
        String id,
        String name,
        PricingDto pricing,
        List<String> features
) {
    public record PricingDto(int monthly, int annual) {}

    public static PlanDto from(SubscriptionPlanConfig.PlanInfo info) {
        return new PlanDto(
                info.id().name(),
                info.name(),
                new PricingDto(info.monthlyPriceInr(), info.annualPriceInr()),
                info.features()
        );
    }

    public static List<PlanDto> fromList(List<SubscriptionPlanConfig.PlanInfo> infos) {
        return infos.stream().map(PlanDto::from).toList();
    }
}
