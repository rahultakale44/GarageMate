package com.garagemate.api.admin.dto;

import lombok.Builder;
import lombok.Getter;

/**
 * GET /api/admin/dashboard response — mirrors original getDashboardStats exactly.
 */
@Getter
@Builder
public class DashboardStatsDto {
    private final long totalUsers;
    private final long totalGarageOwners;
    private final long totalGarages;
    private final long verifiedGarages;
    private final long pendingVerifications;
    private final long activeRequests;
    private final long completedRequests;
    private final long totalRequests;
    private final double totalRevenue;
    private final long pendingComplaints;
    private final VerificationStatsDto verificationStats;

    @Getter @Builder
    public static class VerificationStatsDto {
        private final long approved;
        private final long pending;
        private final long rejected;
        private final long underReview;
    }
}
