package com.garagemate.api.domain.subscription;

import com.garagemate.api.domain.garage.Garage;
import com.garagemate.api.domain.garage.GarageRepository;
import com.garagemate.api.domain.payment.*;
import com.garagemate.api.domain.subscription.dto.*;
import com.garagemate.api.domain.user.User;
import com.garagemate.api.domain.user.UserRepository;
import com.garagemate.api.domain.user.UserRole;
import com.garagemate.api.exception.ApiException;
import com.garagemate.api.integration.razorpay.RazorpayService;
import com.razorpay.Order;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

/**
 * SubscriptionService — mirrors Node.js subscriptionController.ts.
 *
 * Security note on verifySubscriptionPayment:
 *   The original MERN implementation used signature-only verification.
 *   This Java implementation applies the same hardened security pattern as
 *   PaymentService.verifyPayment(): signature + server-side Razorpay API fetch
 *   to confirm status=captured before activating the subscription.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class SubscriptionService {

    private final SubscriptionRepository subscriptionRepository;
    private final PaymentRepository      paymentRepository;
    private final UserRepository         userRepository;
    private final GarageRepository       garageRepository;
    private final RazorpayService        razorpayService;

    // ── GET /api/subscriptions/plans ─────────────────────────────────────────

    public List<PlanDto> getAvailablePlans(UserRole role) {
        return PlanDto.fromList(SubscriptionPlanConfig.purchasablePlansForRole(role));
    }

    // ── GET /api/subscriptions/my ─────────────────────────────────────────────

    @Transactional(readOnly = true)
    public MySubscriptionResponse getMySubscription(Long userId, UserRole role) {
        // Most-recent active/past-due/pending subscription
        List<Subscription> actives = subscriptionRepository.findActiveOrPendingByUserId(userId);

        if (actives.isEmpty()) {
            SubscriptionPlan freePlan = SubscriptionPlanConfig.freePlanFor(role);
            return MySubscriptionResponse.builder()
                    .subscription(null)
                    .plan(freePlan)
                    .status(SubscriptionStatus.ACTIVE)
                    .isFree(true)
                    .build();
        }

        Subscription sub = actives.get(0);
        return MySubscriptionResponse.builder()
                .subscription(SubscriptionDto.from(sub))
                .plan(sub.getPlan())
                .status(sub.getStatus())
                .isFree(false)
                .build();
    }

    // ── POST /api/subscriptions/create-order ──────────────────────────────────

    /**
     * Creates a Razorpay order and a PENDING Subscription record.
     *
     * Idempotency: if a PENDING subscription with the same razorpayOrderId
     * already exists (checkout dismissed and retried), returns the existing order.
     * If an ACTIVE/PAST_DUE subscription exists, throws 400.
     */
    @Transactional
    public CreateSubscriptionOrderResponse createSubscriptionOrder(
            Long userId, UserRole role, CreateOrderRequest req) {

        // 1. Validate plan + role match
        if (!SubscriptionPlanConfig.canPurchase(req.plan(), role)) {
            throw ApiException.forbidden("You are not authorized to purchase this plan");
        }

        // 2. Check for already-active subscription
        List<Subscription> existing = subscriptionRepository.findActiveOrPendingByUserId(userId);
        if (!existing.isEmpty()) {
            Subscription first = existing.get(0);
            // If only PENDING, allow retry (re-use the same order)
            if (first.getStatus() == SubscriptionStatus.PENDING
                    && first.getPlan() == req.plan()
                    && first.getBillingCycle() == req.billingInterval()) {
                log.info("Reusing PENDING subscription {} orderId={} for userId={}",
                        first.getId(), first.getRazorpayOrderId(), userId);
                Payment existingPayment = paymentRepository
                        .findByRazorpayOrderId(first.getRazorpayOrderId()).orElse(null);
                long amountPaise = existingPayment != null
                        ? existingPayment.getAmount().multiply(BigDecimal.valueOf(100)).longValue()
                        : SubscriptionPlanConfig.getPriceInPaise(req.plan(), req.billingInterval());
                return CreateSubscriptionOrderResponse.builder()
                        .orderId(first.getRazorpayOrderId())
                        .amount(amountPaise)
                        .currency("INR")
                        .subscriptionId(first.getId().toString())
                        .build();
            }
            if (first.getStatus() == SubscriptionStatus.ACTIVE
                    || first.getStatus() == SubscriptionStatus.PAST_DUE) {
                throw ApiException.badRequest(
                        "You already have an active subscription. Please cancel it before purchasing a new one.");
            }
        }

        // 3. Validate garage for GARAGE_OWNER
        Garage garage = null;
        if (role == UserRole.GARAGE_OWNER) {
            if (req.garageId() == null || req.garageId().isBlank()) {
                throw ApiException.badRequest("Garage ID is required for garage owner subscriptions");
            }
            Long garageId = parseLongId(req.garageId(), "garageId");
            garage = garageRepository.findById(garageId)
                    .filter(g -> g.getOwner() != null && g.getOwner().getId().equals(userId))
                    .orElseThrow(() -> ApiException.notFound("Garage not found or you do not own this garage"));
        }

        // 4. Server-authoritative price — never from request
        int amountInPaise = SubscriptionPlanConfig.getPriceInPaise(req.plan(), req.billingInterval());
        BigDecimal amountInr = SubscriptionPlanConfig.getPrice(req.plan(), req.billingInterval());

        // 5. Create Razorpay order
        Order rzpOrder = razorpayService.createOrder(amountInPaise,
                "sub_" + req.plan() + "_" + userId + "_" + System.currentTimeMillis());
        String razorpayOrderId = rzpOrder.get("id");

        // 6. Create PENDING subscription
        LocalDateTime now = LocalDateTime.now();
        LocalDateTime periodEnd = SubscriptionPlanConfig.periodEnd(now, req.billingInterval());

        User user = userRepository.findById(userId).orElseThrow();
        Subscription subscription = Subscription.builder()
                .user(user)
                .garage(garage)
                .userRole(role)
                .plan(req.plan())
                .status(SubscriptionStatus.PENDING)
                .billingCycle(req.billingInterval())
                .amount(amountInr)
                .startsAt(now)
                .expiresAt(periodEnd)
                .razorpayOrderId(razorpayOrderId)
                .build();
        Subscription saved = subscriptionRepository.save(subscription);

        // 7. Create CREATED Payment record (links subscription to payment infrastructure)
        Payment payment = Payment.builder()
                .user(user)
                .type(PaymentType.SUBSCRIPTION_PAYMENT)
                .amount(amountInr)
                .razorpayOrderId(razorpayOrderId)
                .status(PaymentStatus.CREATED)
                .metadata("{\"subscriptionId\":" + saved.getId() + "}")
                .build();
        paymentRepository.save(payment);

        log.info("Subscription order created subId={} plan={} orderId={} userId={}",
                saved.getId(), req.plan(), razorpayOrderId, userId);

        return CreateSubscriptionOrderResponse.builder()
                .orderId(razorpayOrderId)
                .amount(((Number) rzpOrder.get("amount")).longValue())
                .currency(rzpOrder.get("currency"))
                .subscriptionId(saved.getId().toString())
                .build();
    }

    // ── POST /api/subscriptions/verify-payment ────────────────────────────────

    /**
     * Security steps (all must pass before activating subscription):
     * 1. Find PENDING subscription by DB id + userId (ownership check).
     * 2. Verify stored razorpayOrderId == submitted orderId.
     * 3. Verify HMAC signature — invalid → 400, NO status mutation.
     * 4. Fetch payment from Razorpay API → confirm status=captured.
     * 5. Verify fetched order_id and amount match stored values.
     * 6. Mark subscription ACTIVE + Payment SUCCESS.
     */
    @Transactional
    public SubscriptionDto verifySubscriptionPayment(
            Long userId, VerifySubscriptionPaymentRequest req) {

        Long subDbId = parseLongId(req.subscriptionId(), "subscriptionId");

        Subscription subscription = subscriptionRepository.findByIdAndUserId(subDbId, userId)
                .orElseThrow(() -> ApiException.notFound("Subscription not found"));

        // Idempotent: already active
        if (subscription.getStatus() == SubscriptionStatus.ACTIVE) {
            log.debug("verifySubscriptionPayment: subscription {} already ACTIVE — idempotent",
                    subDbId);
            return SubscriptionDto.from(subscription);
        }

        if (subscription.getStatus() != SubscriptionStatus.PENDING) {
            throw ApiException.badRequest("Subscription is not in a verifiable state");
        }

        // Step 2: Cross-order spoofing guard
        if (!req.orderId().equals(subscription.getRazorpayOrderId())) {
            log.warn("verifySubscriptionPayment: orderId mismatch for subId={}", subDbId);
            throw ApiException.badRequest("Invalid payment details");
        }

        // Step 3: Verify HMAC signature — does NOT mutate status on failure
        if (!razorpayService.verifySignature(req.orderId(), req.paymentId(), req.signature())) {
            log.warn("verifySubscriptionPayment: invalid signature for subId={} — not mutating",
                    subDbId);
            throw ApiException.badRequest("Invalid payment signature");
        }

        // Step 4: Fetch payment from Razorpay API
        com.razorpay.Payment rzpPayment = razorpayService.fetchPayment(req.paymentId());
        if (rzpPayment == null) {
            log.error("verifySubscriptionPayment: could not fetch from Razorpay for paymentId={}",
                    req.paymentId());
            throw ApiException.serviceUnavailable("Payment gateway unavailable — please try again");
        }

        String rzpStatus  = rzpPayment.get("status");
        String rzpOrderId = rzpPayment.get("order_id");

        // Step 5a: Verify order association
        if (!req.orderId().equals(rzpOrderId)) {
            log.warn("verifySubscriptionPayment: Razorpay order_id mismatch subId={}", subDbId);
            throw ApiException.badRequest("Payment order mismatch");
        }

        // Step 5b: Verify captured status
        if (!"captured".equals(rzpStatus)) {
            String userMsg = switch (rzpStatus) {
                case "authorized" -> "Payment authorized but not yet captured — please wait";
                case "failed"     -> "Payment failed. Please try again.";
                default            -> "Payment not completed (status: " + rzpStatus + ")";
            };
            throw ApiException.badRequest(userMsg);
        }

        // Step 5c: Verify amount
        Number rzpAmount = rzpPayment.get("amount");
        if (rzpAmount != null) {
            long expectedPaise = subscription.getAmount()
                    .multiply(BigDecimal.valueOf(100)).longValue();
            if (rzpAmount.longValue() != expectedPaise) {
                log.error("verifySubscriptionPayment: amount mismatch subId={} expected={} actual={}",
                        subDbId, expectedPaise, rzpAmount.longValue());
                throw ApiException.badRequest("Payment amount mismatch");
            }
        }

        // Step 6: Activate subscription
        LocalDateTime now = LocalDateTime.now();
        subscription.setStatus(SubscriptionStatus.ACTIVE);
        subscription.setStartDate(now);
        subscription.setRazorpayPaymentId(req.paymentId());
        subscriptionRepository.save(subscription);

        // Also update the linked Payment record
        paymentRepository.findByRazorpayOrderId(req.orderId()).ifPresent(payment -> {
            payment.setRazorpayPaymentId(req.paymentId());
            payment.setRazorpaySignature(req.signature());
            payment.setStatus(PaymentStatus.SUCCESS);
            paymentRepository.save(payment);
        });

        log.info("Subscription {} activated for userId={} plan={}",
                subDbId, userId, subscription.getPlan());
        return SubscriptionDto.from(subscription);
    }

    // ── POST /api/subscriptions (legacy create — no Razorpay order) ───────────

    /**
     * Legacy endpoint preserved for API compatibility.
     * Creates a PENDING subscription without a Razorpay order.
     * Frontend should prefer create-order + verify-payment flow instead.
     */
    @Transactional
    public LegacyCreateSubscriptionResponse createSubscription(
            Long userId, UserRole role, CreateOrderRequest req) {

        // Validate plan + role
        if (role == UserRole.USER && req.plan() != SubscriptionPlan.DRIVER_PRO) {
            throw ApiException.badRequest("Invalid plan for user role");
        }
        if (role == UserRole.GARAGE_OWNER
                && req.plan() != SubscriptionPlan.PARTNER_PRO
                && req.plan() != SubscriptionPlan.PARTNER_BUSINESS) {
            throw ApiException.badRequest("Invalid plan for garage owner role");
        }

        // Check existing active/past-due
        List<Subscription> existing = subscriptionRepository.findActiveOrPendingByUserId(userId);
        boolean hasBlocking = existing.stream()
                .anyMatch(s -> s.getStatus() == SubscriptionStatus.ACTIVE
                        || s.getStatus() == SubscriptionStatus.PAST_DUE);
        if (hasBlocking) {
            throw ApiException.badRequest(
                    "You already have an active subscription. Please cancel or upgrade your current plan.");
        }

        // Garage validation
        Garage garage = null;
        if (role == UserRole.GARAGE_OWNER) {
            if (req.garageId() == null || req.garageId().isBlank()) {
                throw ApiException.badRequest("Garage ID is required for garage owner subscriptions");
            }
            Long garageId = parseLongId(req.garageId(), "garageId");
            garage = garageRepository.findById(garageId)
                    .filter(g -> g.getOwner() != null && g.getOwner().getId().equals(userId))
                    .orElseThrow(() -> ApiException.notFound("Garage not found or unauthorized"));
        }

        BigDecimal amount = SubscriptionPlanConfig.getPrice(req.plan(), req.billingInterval());

        LocalDateTime now = LocalDateTime.now();
        LocalDateTime periodEnd = SubscriptionPlanConfig.periodEnd(now, req.billingInterval());

        User user = userRepository.findById(userId).orElseThrow();
        Subscription subscription = Subscription.builder()
                .user(user)
                .garage(garage)
                .userRole(role)
                .plan(req.plan())
                .status(SubscriptionStatus.PENDING)
                .billingCycle(req.billingInterval())
                .amount(amount)
                .startsAt(now)
                .expiresAt(periodEnd)
                .build();

        Subscription saved = subscriptionRepository.save(subscription);
        return new LegacyCreateSubscriptionResponse(SubscriptionDto.from(saved), amount, true);
    }

    public record LegacyCreateSubscriptionResponse(
            SubscriptionDto subscription,
            BigDecimal amount,
            boolean paymentRequired
    ) {}

    // ── POST /api/subscriptions/:id/cancel ────────────────────────────────────

    @Transactional
    public SubscriptionDto cancelSubscription(Long subscriptionId, Long userId, UserRole role) {
        Subscription subscription = subscriptionRepository.findById(subscriptionId)
                .orElseThrow(() -> ApiException.notFound("Subscription not found"));

        // Ownership check (admin or owner)
        if (role != UserRole.ADMIN
                && !subscription.getUser().getId().equals(userId)) {
            throw ApiException.forbidden("Unauthorized to cancel this subscription");
        }

        if (subscription.getStatus() == SubscriptionStatus.CANCELLED) {
            throw ApiException.badRequest("Subscription is already cancelled");
        }

        // Mark for cancellation at period end (don't cancel immediately)
        subscription.setCancelAtPeriodEnd(true);
        subscription.setCancelledAt(LocalDateTime.now());
        subscriptionRepository.save(subscription);

        log.info("Subscription {} marked for cancellation at period end userId={}",
                subscriptionId, userId);
        return SubscriptionDto.from(subscription);
    }

    // ── GET /api/subscriptions/:id ────────────────────────────────────────────

    @Transactional(readOnly = true)
    public SubscriptionDto getSubscription(Long subscriptionId, Long userId, UserRole role) {
        Subscription subscription = subscriptionRepository.findById(subscriptionId)
                .orElseThrow(() -> ApiException.notFound("Subscription not found"));

        if (role != UserRole.ADMIN
                && !subscription.getUser().getId().equals(userId)) {
            throw ApiException.forbidden("Unauthorized to view this subscription");
        }

        return SubscriptionDto.from(subscription, true);
    }

    // ── GET /api/subscriptions (admin) ────────────────────────────────────────

    @Transactional(readOnly = true)
    public AllSubscriptionsResponse getAllSubscriptions(
            String statusStr, String planStr, String userRoleStr, int page, int limit) {

        // Convert nullable string params to enum values (null = no filter)
        SubscriptionStatus statusFilter = null;
        if (statusStr != null && !statusStr.isBlank()) {
            try { statusFilter = SubscriptionStatus.valueOf(statusStr.toUpperCase()); }
            catch (IllegalArgumentException e) {
                throw ApiException.badRequest("Invalid status filter: " + statusStr);
            }
        }

        SubscriptionPlan planFilter = null;
        if (planStr != null && !planStr.isBlank()) {
            try { planFilter = SubscriptionPlan.valueOf(planStr.toUpperCase()); }
            catch (IllegalArgumentException e) {
                throw ApiException.badRequest("Invalid plan filter: " + planStr);
            }
        }

        UserRole roleFilter = null;
        if (userRoleStr != null && !userRoleStr.isBlank()) {
            try { roleFilter = UserRole.valueOf(userRoleStr.toUpperCase()); }
            catch (IllegalArgumentException e) {
                throw ApiException.badRequest("Invalid role filter: " + userRoleStr);
            }
        }

        // Filtering is now done in the DB — totalElements reflects the filtered count
        PageRequest pageable = PageRequest.of(page - 1, limit,
                Sort.by(Sort.Direction.DESC, "createdAt"));
        Page<Subscription> pageResult = subscriptionRepository
                .findAllFiltered(statusFilter, planFilter, roleFilter, pageable);

        List<AllSubscriptionsResponse.StatusBreakdownDto> statusBreakdown =
                subscriptionRepository.countAndRevenueByStatus().stream()
                        .map(row -> AllSubscriptionsResponse.StatusBreakdownDto.builder()
                                ._id(row[0].toString())
                                .count(((Number) row[1]).longValue())
                                .totalRevenue(row[2] instanceof Number n ? n.doubleValue() : 0.0)
                                .build())
                        .toList();

        List<AllSubscriptionsResponse.PlanBreakdownDto> planBreakdown =
                subscriptionRepository.countActiveByPlan().stream()
                        .map(row -> AllSubscriptionsResponse.PlanBreakdownDto.builder()
                                ._id(row[0].toString())
                                .count(((Number) row[1]).longValue())
                                .build())
                        .toList();

        long total = pageResult.getTotalElements();

        return AllSubscriptionsResponse.builder()
                .subscriptions(pageResult.getContent().stream()
                        .map(s -> SubscriptionDto.from(s, true)).toList())
                .pagination(AllSubscriptionsResponse.PaginationDto.builder()
                        .total(total)
                        .page(page)
                        .limit(limit)
                        .pages((long) Math.ceil((double) total / limit))
                        .build())
                .statistics(AllSubscriptionsResponse.StatisticsDto.builder()
                        .statusBreakdown(statusBreakdown)
                        .planBreakdown(planBreakdown)
                        .build())
                .build();
    }

    // ── PATCH /api/subscriptions/:id/status (admin) ───────────────────────────

    @Transactional
    public SubscriptionDto updateSubscriptionStatus(
            Long subscriptionId, SubscriptionStatus newStatus) {

        Subscription subscription = subscriptionRepository.findById(subscriptionId)
                .orElseThrow(() -> ApiException.notFound("Subscription not found"));

        subscription.setStatus(newStatus);
        subscriptionRepository.save(subscription);

        log.info("Admin updated subscription {} → {}", subscriptionId, newStatus);
        return SubscriptionDto.from(subscription);
    }

    // ── Webhook helper (called from PaymentService) ───────────────────────────

    /**
     * Activates a PENDING subscription after Razorpay webhook captures payment.
     * Idempotent — if already ACTIVE, skips.
     */
    @Transactional
    public void activateByOrderId(String razorpayOrderId) {
        subscriptionRepository
                .findByRazorpayOrderIdAndStatus(razorpayOrderId, SubscriptionStatus.PENDING)
                .ifPresent(sub -> {
                    sub.setStatus(SubscriptionStatus.ACTIVE);
                    sub.setStartDate(LocalDateTime.now());
                    subscriptionRepository.save(sub);
                    log.info("Webhook: Subscription {} activated via orderId={}",
                            sub.getId(), razorpayOrderId);
                });
    }

    // ── Helpers ───────────────────────────────────────────────────────────────

    private Long parseLongId(String id, String fieldName) {
        try {
            return Long.parseLong(id);
        } catch (NumberFormatException e) {
            throw ApiException.badRequest("Invalid " + fieldName + ": " + id);
        }
    }
}
