package com.garagemate.api.domain.subscription.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import lombok.Builder;
import lombok.Getter;

import java.util.List;

/**
 * GET /api/subscriptions (admin) response.
 * Mirrors original: { subscriptions, pagination, statistics }
 */
@Getter
@Builder
@JsonInclude(JsonInclude.Include.NON_NULL)
public class AllSubscriptionsResponse {

    private final List<SubscriptionDto> subscriptions;
    private final PaginationDto pagination;
    private final StatisticsDto statistics;

    @Getter @Builder
    public static class PaginationDto {
        private final long total;
        private final int  page;
        private final int  limit;
        private final long pages;
    }

    @Getter @Builder
    public static class StatisticsDto {
        private final List<StatusBreakdownDto> statusBreakdown;
        private final List<PlanBreakdownDto>   planBreakdown;
    }

    /** Mirrors original: { _id: status, count, totalRevenue } */
    @Getter @Builder
    public static class StatusBreakdownDto {
        private final String _id;
        private final long   count;
        private final double totalRevenue;
    }

    /** Mirrors original: { _id: plan, count } */
    @Getter @Builder
    public static class PlanBreakdownDto {
        private final String _id;
        private final long   count;
    }
}
