package com.garagemate.api.domain.subscription;

import com.garagemate.api.common.ApiResponse;
import com.garagemate.api.domain.subscription.dto.*;
import com.garagemate.api.domain.user.UserRole;
import com.garagemate.api.security.UserPrincipal;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * Subscription endpoints — mirrors Node.js subscriptions.ts routes exactly.
 *
 * Path ordering: /plans, /my, /create-order, /verify-payment declared BEFORE /{id}
 * to prevent those literal segments being matched as ID values.
 *
 * GET  /api/subscriptions/plans           authenticate          → getAvailablePlans
 * GET  /api/subscriptions/my              authenticate          → getMySubscription
 * POST /api/subscriptions/create-order    authenticate          → createSubscriptionOrder
 * POST /api/subscriptions/verify-payment  authenticate          → verifySubscriptionPayment
 * POST /api/subscriptions                 authenticate          → createSubscription (legacy)
 * POST /api/subscriptions/:id/cancel      authenticate          → cancelSubscription
 * GET  /api/subscriptions/:id             authenticate          → getSubscription
 * GET  /api/subscriptions                 authenticate + ADMIN  → getAllSubscriptions
 * PATCH /api/subscriptions/:id/status     authenticate + ADMIN  → updateSubscriptionStatus
 */
@RestController
@RequestMapping("/api/subscriptions")
@RequiredArgsConstructor
public class SubscriptionController {

    private final SubscriptionService subscriptionService;

    // ── GET /api/subscriptions/plans ─────────────────────────────────────────

    @GetMapping("/plans")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<ApiResponse<List<PlanDto>>> getAvailablePlans(
            @AuthenticationPrincipal UserPrincipal principal) {

        List<PlanDto> plans = subscriptionService.getAvailablePlans(principal.getRole());
        return ResponseEntity.ok(ApiResponse.success(plans));
    }

    // ── GET /api/subscriptions/my ─────────────────────────────────────────────

    @GetMapping("/my")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<ApiResponse<MySubscriptionResponse>> getMySubscription(
            @AuthenticationPrincipal UserPrincipal principal) {

        MySubscriptionResponse resp = subscriptionService.getMySubscription(
                principal.getUserId(), principal.getRole());
        return ResponseEntity.ok(ApiResponse.success(resp));
    }

    // ── POST /api/subscriptions/create-order ──────────────────────────────────

    @PostMapping("/create-order")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<ApiResponse<CreateSubscriptionOrderResponse>> createSubscriptionOrder(
            @AuthenticationPrincipal UserPrincipal principal,
            @Valid @RequestBody CreateOrderRequest req) {

        CreateSubscriptionOrderResponse resp = subscriptionService.createSubscriptionOrder(
                principal.getUserId(), principal.getRole(), req);
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.success(
                        "Subscription order created. Please complete payment.", resp));
    }

    // ── POST /api/subscriptions/verify-payment ────────────────────────────────

    @PostMapping("/verify-payment")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<ApiResponse<SubscriptionDto>> verifySubscriptionPayment(
            @AuthenticationPrincipal UserPrincipal principal,
            @Valid @RequestBody VerifySubscriptionPaymentRequest req) {

        SubscriptionDto dto = subscriptionService.verifySubscriptionPayment(
                principal.getUserId(), req);
        return ResponseEntity.ok(ApiResponse.success(
                "Payment verified successfully. Your subscription is now active!", dto));
    }

    // ── POST /api/subscriptions (legacy) ──────────────────────────────────────

    @PostMapping
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<ApiResponse<SubscriptionService.LegacyCreateSubscriptionResponse>>
            createSubscription(
            @AuthenticationPrincipal UserPrincipal principal,
            @Valid @RequestBody CreateOrderRequest req) {

        SubscriptionService.LegacyCreateSubscriptionResponse resp =
                subscriptionService.createSubscription(
                        principal.getUserId(), principal.getRole(), req);
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.success(
                        "Subscription created. Please complete payment to activate.", resp));
    }

    // ── POST /api/subscriptions/:id/cancel ───────────────────────────────────

    @PostMapping("/{id}/cancel")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<ApiResponse<SubscriptionDto>> cancelSubscription(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable Long id) {

        SubscriptionDto dto = subscriptionService.cancelSubscription(
                id, principal.getUserId(), principal.getRole());
        return ResponseEntity.ok(ApiResponse.success(
                "Subscription will be cancelled at the end of the current billing period", dto));
    }

    // ── GET /api/subscriptions (admin) — declared BEFORE /{id} ──────────────
    // Spring matches literal paths before path-variable patterns, so this is safe.

    @GetMapping
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<ApiResponse<AllSubscriptionsResponse>> getAllSubscriptions(
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String plan,
            @RequestParam(required = false) String role,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "20") int limit) {

        AllSubscriptionsResponse resp = subscriptionService.getAllSubscriptions(
                status, plan, role, page, limit);
        return ResponseEntity.ok(ApiResponse.success(resp));
    }

    // ── GET /api/subscriptions/:id ────────────────────────────────────────────

    @GetMapping("/{id}")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<ApiResponse<SubscriptionDto>> getSubscription(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable Long id) {

        SubscriptionDto dto = subscriptionService.getSubscription(
                id, principal.getUserId(), principal.getRole());
        return ResponseEntity.ok(ApiResponse.success(dto));
    }

    // ── PATCH /api/subscriptions/:id/status (admin) ───────────────────────────

    @PatchMapping("/{id}/status")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<ApiResponse<SubscriptionDto>> updateSubscriptionStatus(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable Long id,
            @Valid @RequestBody UpdateStatusRequest req) {

        SubscriptionDto dto = subscriptionService.updateSubscriptionStatus(id, req.status());
        return ResponseEntity.ok(ApiResponse.success("Subscription status updated", dto));
    }
}
