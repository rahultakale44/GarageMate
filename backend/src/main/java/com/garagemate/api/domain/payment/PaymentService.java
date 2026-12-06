package com.garagemate.api.domain.payment;

import com.garagemate.api.common.AppConstants;
import com.garagemate.api.domain.garage.Garage;
import com.garagemate.api.domain.garage.GarageRepository;
import com.garagemate.api.domain.notification.NotificationService;
import com.garagemate.api.domain.notification.NotificationType;
import com.garagemate.api.domain.payment.dto.*;
import com.garagemate.api.domain.quotation.Quotation;
import com.garagemate.api.domain.quotation.QuotationRepository;
import com.garagemate.api.domain.quotation.QuotationStatus;
import com.garagemate.api.domain.request.AssistanceRequest;
import com.garagemate.api.domain.request.AssistanceRequestRepository;
import com.garagemate.api.domain.request.RequestStatus;
import com.garagemate.api.domain.subscription.SubscriptionService;
import com.garagemate.api.domain.user.User;
import com.garagemate.api.domain.user.UserRepository;
import com.garagemate.api.domain.user.UserRole;
import com.garagemate.api.exception.ApiException;
import com.garagemate.api.integration.razorpay.RazorpayService;
import com.razorpay.Order;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

/**
 * PaymentService.
 *
 * Security and reliability improvements over Phase 2g initial implementation:
 *
 * 1. CAPTURE VERIFICATION: verifyPayment now fetches the payment from Razorpay API
 *    after signature validation to confirm status=captured before marking SUCCESS.
 *    Invalid signature no longer mutates payment status.
 *
 * 2. UNIFIED FULFILMENT: fulfillBookingPayment is called from BOTH verifyPayment
 *    and handleWebhookCaptured — single idempotent implementation.
 *    Race condition fixed: webhook captured event now also triggers request transition.
 *
 * 3. INVALID SIGNATURE: does NOT set status=FAILED. Only Razorpay-trusted evidence
 *    (webhook or server-side fetch) causes failure transitions.
 *
 * 4. RETRY ON CREATED: createBookingOrder returns existing CREATED payment if one
 *    exists for the same request (checkout dismiss retry). Creates a new order only
 *    if no active non-failed payment exists.
 *
 * 5. GARAGE EARNINGS: totalEarnings preserved (SUCCESS+DEMO_PAID for API compat).
 *    realEarnings added (SUCCESS only) to separate actual revenue from demo.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class PaymentService {

    private final PaymentRepository           paymentRepository;
    private final AssistanceRequestRepository requestRepository;
    private final GarageRepository            garageRepository;
    private final UserRepository              userRepository;
    private final RazorpayService             razorpayService;
    private final NotificationService         notificationService;
    private final QuotationRepository         quotationRepository;

    /** Lazy to break circular dependency: PaymentService ↔ SubscriptionService */
    @Lazy
    private final SubscriptionService subscriptionService;

    @org.springframework.context.annotation.Lazy
    private final com.garagemate.api.websocket.RealTimeEventService realTimeEventService;

    @Value("${app.demo-mode:false}")
    private boolean demoMode;

    // Statuses that mean the booking order is already in progress or complete.
    // A FAILED payment is NOT in this list — it allows a legitimate retry.
    private static final List<PaymentStatus> BLOCKING_STATUSES =
            List.of(PaymentStatus.CREATED, PaymentStatus.PENDING, PaymentStatus.SUCCESS,
                    PaymentStatus.DEMO_PAID);

    // ── POST /api/payments/create-booking-order ───────────────────────────────

    /**
     * Creates (or reuses) a Razorpay order for the booking fee.
     *
     * Retry strategy (checkout-dismiss fix):
     *   If a CREATED payment already exists for this request, return its existing
     *   order details. This lets a user who dismissed Checkout retry without creating
     *   a duplicate Razorpay order.
     *
     * New order is created only when no active (CREATED/PENDING/SUCCESS) payment
     * exists for this request+type. FAILED payments do not block a retry.
     */
    @Transactional
    public CreateOrderResponse createBookingOrder(Long userId, String requestIdStr) {
        Long requestId = parseLongId(requestIdStr, "requestId");

        AssistanceRequest request = requestRepository.findByIdAndUserId(requestId, userId)
                .orElseThrow(() -> ApiException.notFound("Request not found"));

        if (request.getStatus() != RequestStatus.PAYMENT_PENDING) {
            throw ApiException.badRequest(
                    "Payment already completed or request not in payment-pending state");
        }

        // Check for an already-active payment for this request
        Optional<Payment> existingOpt = paymentRepository
                .findActiveByRequestIdAndType(requestId, PaymentType.BOOKING_FEE);

        if (existingOpt.isPresent()) {
            Payment existing = existingOpt.get();

            // Already SUCCESS/DEMO_PAID — booking fee was paid
            if (existing.getStatus() == PaymentStatus.SUCCESS
                    || existing.getStatus() == PaymentStatus.DEMO_PAID) {
                throw ApiException.badRequest("Payment already completed for this request");
            }

            // CREATED or PENDING — Checkout was dismissed; reuse the existing Razorpay order
            // This avoids creating multiple Razorpay orders for the same booking
            log.info("Reusing existing payment {} orderId={} for request {}",
                    existing.getId(), existing.getRazorpayOrderId(), requestId);
            return CreateOrderResponse.builder()
                    .orderId(existing.getRazorpayOrderId())
                    .amount(existing.getAmount()
                            .multiply(BigDecimal.valueOf(100)).longValue())
                    .currency("INR")
                    .paymentId(existing.getId().toString())
                    .build();
        }

        User user = userRepository.findById(userId).orElseThrow();

        BigDecimal bookingFee = request.getBookingFee();
        int amountInPaise = bookingFee.multiply(BigDecimal.valueOf(100)).intValueExact();

        Order rzpOrder = razorpayService.createOrder(amountInPaise,
                "booking_" + requestId + "_" + System.currentTimeMillis());

        String razorpayOrderId = rzpOrder.get("id");

        Payment payment = Payment.builder()
                .user(user)
                .request(request)
                .type(PaymentType.BOOKING_FEE)
                .amount(bookingFee)
                .razorpayOrderId(razorpayOrderId)
                .status(PaymentStatus.CREATED)
                .build();

        Payment saved = paymentRepository.save(payment);
        log.info("Booking order created paymentId={} orderId={} requestId={}",
                saved.getId(), razorpayOrderId, requestId);

        return CreateOrderResponse.builder()
                .orderId(razorpayOrderId)
                .amount(((Number) rzpOrder.get("amount")).longValue())
                .currency(rzpOrder.get("currency"))
                .paymentId(saved.getId().toString())
                .build();
    }

    // ── POST /api/payments/verify ─────────────────────────────────────────────

    /**
     * Verifies a Razorpay payment callback.
     *
     * Security steps (all must pass before marking SUCCESS):
     * 1. Locate payment by DB ID + userId (prevents cross-user access).
     * 2. Verify stored razorpayOrderId == submitted orderId (cross-order spoofing guard).
     * 3. Verify HMAC signature — if invalid, return 400 WITHOUT mutating payment status.
     * 4. Fetch payment from Razorpay API to confirm status=captured (server-side truth).
     * 5. Verify fetched payment's order_id matches stored orderId.
     * 6. Verify captured amount matches stored amount.
     * 7. Mark SUCCESS and persist Razorpay IDs.
     * 8. Call shared idempotent fulfillBookingPayment (request transition + notifications).
     *
     * API failures during step 4: return 503, do not change payment status.
     */
    @Transactional
    public PaymentDto verifyPayment(Long userId, VerifyPaymentRequest req) {
        Long paymentDbId = parseLongId(req.paymentDbId(), "paymentDbId");

        Payment payment = paymentRepository.findByIdAndUserId(paymentDbId, userId)
                .orElseThrow(() -> ApiException.notFound("Payment not found"));

        // Step 2: Cross-order spoofing guard
        if (!req.orderId().equals(payment.getRazorpayOrderId())) {
            log.warn("verifyPayment: orderId mismatch — possible spoofing attempt");
            throw ApiException.badRequest("Invalid payment details");
        }

        // Step 3: Idempotent — already verified
        if (payment.getStatus() == PaymentStatus.SUCCESS
                || payment.getStatus() == PaymentStatus.DEMO_PAID) {
            return PaymentDto.from(payment);
        }

        // Step 3: Verify HMAC signature — DOES NOT mutate status on failure
        if (!razorpayService.verifySignature(
                req.orderId(), req.paymentId(), req.signature())) {
            // Log security event without exposing any secret material
            log.warn("verifyPayment: invalid signature for paymentId={} — not mutating status",
                    paymentDbId);
            throw ApiException.badRequest("Invalid payment signature");
        }

        // Step 4: Fetch payment from Razorpay to confirm capture status
        com.razorpay.Payment rzpPayment = razorpayService.fetchPayment(req.paymentId());
        if (rzpPayment == null) {
            // Razorpay API unavailable or unconfigured — do not change payment status
            log.error("verifyPayment: could not fetch payment from Razorpay for paymentId={}",
                    req.paymentId());
            throw ApiException.serviceUnavailable(
                    "Payment gateway unavailable — please try again or contact support");
        }

        String rzpStatus  = rzpPayment.get("status");
        String rzpOrderId = rzpPayment.get("order_id");

        // Step 5: Verify order association
        if (!req.orderId().equals(rzpOrderId)) {
            log.warn("verifyPayment: Razorpay order_id mismatch: submitted={} fetched={}",
                    req.orderId(), rzpOrderId);
            throw ApiException.badRequest("Payment order mismatch");
        }

        // Step 6: Verify captured status
        if (!"captured".equals(rzpStatus)) {
            log.warn("verifyPayment: payment not captured, status={} paymentId={}",
                    rzpStatus, req.paymentId());
            String userMessage = switch (rzpStatus) {
                case "authorized" -> "Payment is authorized but not yet captured — please wait";
                case "failed"     -> "Payment failed. Please try again.";
                default            -> "Payment not completed (status: " + rzpStatus + ")";
            };
            throw ApiException.badRequest(userMessage);
        }

        // Step 6b: Verify amount
        Number rzpAmount = rzpPayment.get("amount");
        if (rzpAmount != null) {
            long expectedPaise = payment.getAmount()
                    .multiply(BigDecimal.valueOf(100)).longValue();
            long actualPaise   = rzpAmount.longValue();
            if (actualPaise != expectedPaise) {
                log.error("verifyPayment: amount mismatch — expected={} actual={} paymentId={}",
                        expectedPaise, actualPaise, paymentDbId);
                throw ApiException.badRequest("Payment amount mismatch");
            }
        }

        // Step 7: Mark SUCCESS and persist
        payment.setRazorpayPaymentId(req.paymentId());
        payment.setRazorpaySignature(req.signature());
        payment.setStatus(PaymentStatus.SUCCESS);
        paymentRepository.save(payment);

        // Step 8: Fulfil based on payment type
        if (payment.getType() == PaymentType.FINAL_SERVICE_PAYMENT) {
            fulfillFinalPayment(payment, userId);
        } else if (payment.getType() == PaymentType.SUBSCRIPTION_PAYMENT) {
            // Subscription activation is handled by SubscriptionService.verifySubscriptionPayment.
            // The Payment record is already marked SUCCESS above; no extra fulfilment needed here.
            log.info("verifyPayment: SUBSCRIPTION_PAYMENT {} marked SUCCESS — activation handled by SubscriptionService",
                    payment.getId());
        } else {
            fulfillBookingPayment(payment, userId);
        }

        log.info("Payment verified paymentId={} requestId={}",
                payment.getId(),
                payment.getRequest() != null ? payment.getRequest().getId() : "n/a");
        return PaymentDto.from(payment);
    }

    // ── POST /api/payments/webhook ────────────────────────────────────────────

    /**
     * Handles Razorpay webhook events.
     * Raw body must be the exact bytes received — not reserialised JSON.
     *
     * payment.captured: marks SUCCESS + calls fulfillBookingPayment.
     * payment.failed:   marks FAILED only if not already SUCCESS (never downgrades).
     */
    public void handleWebhook(String rawBody, String razorpaySignature) {
        // Verify signature FIRST
        if (!razorpayService.verifyWebhookSignature(rawBody, razorpaySignature)) {
            throw ApiException.badRequest("Invalid webhook signature");
        }

        org.json.JSONObject payload = new org.json.JSONObject(rawBody);
        String event = payload.optString("event");

        if (payload.isNull("payload")) {
            log.debug("Webhook event {} has no payload — skipping", event);
            return;
        }

        org.json.JSONObject paymentEntity = payload
                .getJSONObject("payload")
                .optJSONObject("payment") != null
                ? payload.getJSONObject("payload").getJSONObject("payment")
                        .optJSONObject("entity")
                : null;

        if (paymentEntity == null) {
            log.debug("Webhook event {} has no payment entity — skipping", event);
            return;
        }

        String razorpayPaymentId = paymentEntity.optString("id");
        String razorpayOrderId   = paymentEntity.optString("order_id");
        int    eventAmountPaise  = paymentEntity.optInt("amount", -1);
        String eventCurrency     = paymentEntity.optString("currency");

        switch (event) {
            case "payment.captured" ->
                    handleWebhookCaptured(razorpayPaymentId, razorpayOrderId,
                            eventAmountPaise, eventCurrency);
            case "payment.failed"   ->
                    handleWebhookFailed(razorpayOrderId,
                            paymentEntity.optString("error_description"));
            default -> log.debug("Unhandled Razorpay webhook event: {}", event);
        }
    }

    @Transactional
    protected void handleWebhookCaptured(String razorpayPaymentId, String razorpayOrderId,
                                         int eventAmountPaise, String eventCurrency) {
        Payment payment = paymentRepository.findByRazorpayPaymentId(razorpayPaymentId)
                .or(() -> paymentRepository.findByRazorpayOrderId(razorpayOrderId))
                .orElse(null);

        if (payment == null) {
            log.warn("Webhook payment.captured: no matching payment for paymentId={} orderId={}",
                    razorpayPaymentId, razorpayOrderId);
            return;
        }

        // ── Identity consistency: both event identifiers must agree with the stored record ──
        //
        // Check 1 — orderId agreement: whichever path matched, the stored orderId must
        // equal the event orderId.  Guards against a paymentId-hit that belongs to a
        // different order than the one in the event.
        if (payment.getRazorpayOrderId() != null
                && razorpayOrderId != null && !razorpayOrderId.isBlank()
                && !payment.getRazorpayOrderId().equals(razorpayOrderId)) {
            log.warn("Webhook payment.captured: orderId mismatch — stored={} event={} " +
                     "for paymentId={} — ignoring",
                    payment.getRazorpayOrderId(), razorpayOrderId, razorpayPaymentId);
            return;
        }

        // Check 2 — paymentId agreement: if the stored record already has a paymentId
        // (set by a prior capture or verifyPayment call), it must equal the event paymentId.
        // This catches the case where the orderId-fallback returned a Payment that has
        // already been associated with a *different* Razorpay payment.
        String storedPaymentId = payment.getRazorpayPaymentId();
        if (storedPaymentId != null && !storedPaymentId.isBlank()
                && razorpayPaymentId != null && !razorpayPaymentId.isBlank()
                && !storedPaymentId.equals(razorpayPaymentId)) {
            log.warn("Webhook payment.captured: paymentId mismatch — stored={} event={} " +
                     "for orderId={} — ignoring",
                    storedPaymentId, razorpayPaymentId, razorpayOrderId);
            return;
        }

        // ── Amount / currency consistency ──────────────────────────────────────────────
        //
        // For SUBSCRIPTION_PAYMENT: amount and currency are required to be present and
        // valid — missing or invalid values must not silently pass for subscriptions.
        // For other payment types (BOOKING_FEE, FINAL_SERVICE_PAYMENT) the original
        // lenient behaviour is preserved (non-positive amount → skip check).
        boolean isSubscription = payment.getType() == PaymentType.SUBSCRIPTION_PAYMENT;

        if (payment.getAmount() != null) {
            // Convert stored INR amount to paise using exact integer arithmetic.
            // payment.amount has scale=2 (e.g. 199.00); multiply by 100 to get paise.
            // Use BigDecimal.valueOf(100) and compareTo to avoid floating-point.
            java.math.BigDecimal storedPaiseBd =
                    payment.getAmount().multiply(java.math.BigDecimal.valueOf(100));

            if (isSubscription) {
                // Strict: amount must be present (> 0) and must match exactly
                if (eventAmountPaise <= 0) {
                    log.warn("Webhook payment.captured: missing or invalid amount={} " +
                             "for SUBSCRIPTION_PAYMENT paymentId={} — ignoring",
                            eventAmountPaise, razorpayPaymentId);
                    return;
                }
                java.math.BigDecimal eventPaiseBd =
                        java.math.BigDecimal.valueOf(eventAmountPaise);
                if (storedPaiseBd.compareTo(eventPaiseBd) != 0) {
                    log.warn("Webhook payment.captured: amount mismatch " +
                             "(storedPaise={} eventPaise={}) for paymentId={} — ignoring",
                            storedPaiseBd, eventAmountPaise, razorpayPaymentId);
                    return;
                }
            } else if (eventAmountPaise > 0) {
                // Lenient: only check when value is supplied and positive
                java.math.BigDecimal eventPaiseBd =
                        java.math.BigDecimal.valueOf(eventAmountPaise);
                if (storedPaiseBd.compareTo(eventPaiseBd) != 0) {
                    log.warn("Webhook payment.captured: amount mismatch " +
                             "(storedPaise={} eventPaise={}) for paymentId={} — ignoring",
                            storedPaiseBd, eventAmountPaise, razorpayPaymentId);
                    return;
                }
            }
        }

        // Currency: GarageMate only processes INR.
        // For SUBSCRIPTION_PAYMENT: currency must be present and equal to INR.
        // For other types: only checked when currency is present in the event.
        boolean currencyPresent = eventCurrency != null && !eventCurrency.isBlank();
        if (isSubscription) {
            if (!currencyPresent || !"INR".equals(eventCurrency)) {
                log.warn("Webhook payment.captured: missing or non-INR currency='{}' " +
                         "for SUBSCRIPTION_PAYMENT paymentId={} — ignoring",
                        eventCurrency, razorpayPaymentId);
                return;
            }
        } else if (currencyPresent && !"INR".equals(eventCurrency)) {
            log.warn("Webhook payment.captured: unexpected currency={} for paymentId={} — ignoring",
                    eventCurrency, razorpayPaymentId);
            return;
        }

        // ── Idempotent: skip if already SUCCESS ────────────────────────────────────────
        if (payment.getStatus() == PaymentStatus.SUCCESS) {
            log.debug("Webhook payment.captured: payment {} already SUCCESS — skipping",
                    payment.getId());
            return;
        }

        if (payment.getStatus() == PaymentStatus.CREATED
                || payment.getStatus() == PaymentStatus.PENDING) {
            if (razorpayPaymentId != null && !razorpayPaymentId.isBlank()) {
                payment.setRazorpayPaymentId(razorpayPaymentId);
            }
            payment.setStatus(PaymentStatus.SUCCESS);
            paymentRepository.save(payment);

            if (payment.getType() == PaymentType.FINAL_SERVICE_PAYMENT) {
                fulfillFinalPayment(payment, null);
            } else if (payment.getType() == PaymentType.SUBSCRIPTION_PAYMENT) {
                subscriptionService.activateByOrderId(razorpayOrderId);
            } else {
                fulfillBookingPayment(payment, null);
            }

            log.info("Webhook payment.captured: payment {} → SUCCESS + fulfilment triggered",
                    payment.getId());
        }
    }

    @Transactional
    protected void handleWebhookFailed(String razorpayOrderId, String reason) {
        Payment payment = paymentRepository.findByRazorpayOrderId(razorpayOrderId)
                .orElse(null);

        if (payment == null) {
            log.warn("Webhook payment.failed: no matching order {}", razorpayOrderId);
            return;
        }

        // NEVER downgrade a SUCCESS payment (out-of-order event protection)
        if (payment.getStatus() == PaymentStatus.SUCCESS
                || payment.getStatus() == PaymentStatus.DEMO_PAID) {
            log.warn("Webhook payment.failed for already-SUCCESS payment {} — ignoring",
                    payment.getId());
            return;
        }

        payment.setStatus(PaymentStatus.FAILED);
        payment.setFailureReason(reason);
        paymentRepository.save(payment);
        log.info("Webhook payment.failed: payment {} → FAILED", payment.getId());
    }

    // ── POST /api/payments/demo/create-order ─────────────────────────────────

    @Transactional
    public CreateOrderResponse createDemoBookingOrder(Long userId, String requestIdStr) {
        if (!demoMode) {
            throw ApiException.forbidden("Demo payments are only available in demo mode");
        }

        Long requestId = parseLongId(requestIdStr, "requestId");

        AssistanceRequest request = requestRepository.findByIdAndUserId(requestId, userId)
                .orElseThrow(() -> ApiException.notFound("Request not found"));

        if (request.getStatus() != RequestStatus.PAYMENT_PENDING
                && request.getStatus() != RequestStatus.DRAFT) {
            throw ApiException.badRequest("Payment already completed or request invalid");
        }

        if (paymentRepository.existsByRequestIdAndTypeAndStatusIn(
                requestId, PaymentType.DEMO_BOOKING_FEE,
                List.of(PaymentStatus.SUCCESS, PaymentStatus.DEMO_PAID,
                        PaymentStatus.PENDING, PaymentStatus.CREATED))) {
            throw ApiException.badRequest("Payment already exists for this request");
        }

        if (request.getStatus() == RequestStatus.DRAFT) {
            request.addStatusHistory(RequestStatus.PAYMENT_PENDING, userId,
                    "Demo payment initiated");
            requestRepository.save(request);
        }

        User user = userRepository.findById(userId).orElseThrow();
        String demoOrderId = "demo_order_" + System.currentTimeMillis()
                + "_" + Long.toHexString(Double.doubleToLongBits(Math.random())).substring(0, 6);

        Payment payment = Payment.builder()
                .user(user)
                .request(request)
                .garage(request.getGarage())
                .type(PaymentType.DEMO_BOOKING_FEE)
                .amount(request.getBookingFee())
                .razorpayOrderId(demoOrderId)
                .status(PaymentStatus.CREATED)
                .metadata("{\"isDemoPayment\":true}")
                .build();

        Payment saved = paymentRepository.save(payment);
        log.info("Demo order created paymentId={} requestId={}", saved.getId(), requestId);

        return CreateOrderResponse.builder()
                .orderId(demoOrderId)
                .amount(request.getBookingFee()
                        .multiply(BigDecimal.valueOf(100)).longValue())
                .currency("INR")
                .paymentId(saved.getId().toString())
                .isDemoMode(true)
                .build();
    }

    // ── POST /api/payments/demo/confirm ───────────────────────────────────────

    @Transactional
    public PaymentDto confirmDemoPayment(Long userId, String paymentDbIdStr) {
        if (!demoMode) {
            throw ApiException.forbidden("Demo payments are only available in demo mode");
        }

        Long paymentDbId = parseLongId(paymentDbIdStr, "paymentDbId");

        Payment payment = paymentRepository.findByIdAndUserId(paymentDbId, userId)
                .orElseThrow(() -> ApiException.notFound("Demo payment not found"));

        if (payment.getType() != PaymentType.DEMO_BOOKING_FEE) {
            throw ApiException.badRequest("Not a valid demo payment");
        }

        if (payment.getStatus() == PaymentStatus.DEMO_PAID) {
            throw ApiException.badRequest("Demo payment already confirmed");
        }

        payment.setStatus(PaymentStatus.DEMO_PAID);
        payment.setRazorpayPaymentId("demo_pay_" + System.currentTimeMillis());
        paymentRepository.save(payment);

        fulfillBookingPayment(payment, userId);

        log.info("Demo payment confirmed paymentId={}", payment.getId());
        return PaymentDto.from(payment);
    }

    // ── GET /api/payments/my ──────────────────────────────────────────────────

    @Transactional(readOnly = true)
    public List<PaymentDto> getMyPayments(Long userId) {
        return paymentRepository.findByUserIdOrderByCreatedAtDesc(userId)
                .stream().map(PaymentDto::from).toList();
    }

    // ── GET /api/payments/garage ──────────────────────────────────────────────

    /**
     * Garage payment history.
     *
     * totalEarnings = SUCCESS + DEMO_PAID (preserves original MERN contract).
     * realEarnings  = SUCCESS only (actual collected revenue, excluding demo).
     * Both are returned. Frontend can display either as appropriate.
     */
    @Transactional(readOnly = true)
    public GaragePaymentSummaryDto getGaragePayments(Long ownerId) {
        Garage garage = garageRepository.findByOwnerId(ownerId)
                .orElseThrow(() -> ApiException.notFound("Garage not found"));

        List<Payment> payments = paymentRepository
                .findByGarageIdAndStatusInOrderByCreatedAtDesc(
                        garage.getId(),
                        List.of(PaymentStatus.SUCCESS, PaymentStatus.DEMO_PAID));

        BigDecimal total = payments.stream()
                .map(Payment::getAmount)
                .reduce(BigDecimal.ZERO, BigDecimal::add);

        BigDecimal real = payments.stream()
                .filter(p -> p.getStatus() == PaymentStatus.SUCCESS)
                .map(Payment::getAmount)
                .reduce(BigDecimal.ZERO, BigDecimal::add);

        return GaragePaymentSummaryDto.builder()
                .payments(payments.stream().map(PaymentDto::from).toList())
                .totalEarnings(total)
                .realEarnings(real)
                .build();
    }

    // ── GET /api/payments/{id} ────────────────────────────────────────────────

    @Transactional(readOnly = true)
    public PaymentDto getPayment(Long paymentId, Long principalId, String principalRole) {
        Payment payment = paymentRepository.findById(paymentId)
                .orElseThrow(() -> ApiException.notFound("Payment not found"));

        boolean isUser    = payment.getUser().getId().equals(principalId);
        boolean isAdmin   = "ADMIN".equals(principalRole);
        boolean isGarageOwner = false;

        if (!isUser && !isAdmin && payment.getGarage() != null) {
            isGarageOwner = garageRepository.findByOwnerId(principalId)
                    .map(g -> g.getId().equals(payment.getGarage().getId()))
                    .orElse(false);
        }

        if (!isUser && !isGarageOwner && !isAdmin) {
            throw ApiException.forbidden("Access denied");
        }

        return PaymentDto.from(payment);
    }

    // ── POST /api/payments/create-final-order ────────────────────────────────

    /**
     * Creates (or reuses) a Razorpay order for the final service payment.
     *
     * Pre-conditions:
     *   - Request must belong to userId
     *   - Request must be in QUOTATION_APPROVED or FINAL_PAYMENT_PENDING status
     *   - An APPROVED quotation must exist for the request
     *   - No duplicate active FINAL_SERVICE_PAYMENT may already exist
     *
     * Amount: taken from approved quotation's totalAmount (server truth, never frontend).
     */
    @Transactional
    public CreateOrderResponse createFinalOrder(Long userId, String requestIdStr) {
        Long requestId = parseLongId(requestIdStr, "requestId");

        AssistanceRequest request = requestRepository.findByIdAndUserId(requestId, userId)
                .orElseThrow(() -> ApiException.notFound("Request not found"));

        if (request.getStatus() != RequestStatus.QUOTATION_APPROVED
                && request.getStatus() != RequestStatus.FINAL_PAYMENT_PENDING) {
            throw ApiException.badRequest(
                    "Request must have an approved quotation before final payment");
        }

        // Check for already-active final payment
        Optional<Payment> existingOpt = paymentRepository
                .findActiveByRequestIdAndType(requestId, PaymentType.FINAL_SERVICE_PAYMENT);

        if (existingOpt.isPresent()) {
            Payment existing = existingOpt.get();
            if (existing.getStatus() == PaymentStatus.SUCCESS) {
                throw ApiException.badRequest("Final payment already completed for this request");
            }
            // CREATED/PENDING — reuse the existing Razorpay order
            log.info("Reusing existing final payment {} orderId={} for request {}",
                    existing.getId(), existing.getRazorpayOrderId(), requestId);
            return CreateOrderResponse.builder()
                    .orderId(existing.getRazorpayOrderId())
                    .amount(existing.getAmount()
                            .multiply(BigDecimal.valueOf(100)).longValue())
                    .currency("INR")
                    .paymentId(existing.getId().toString())
                    .build();
        }

        // Find the approved quotation — the totalAmount is server truth
        Quotation quotation = quotationRepository
                .findFirstByRequestIdAndStatusOrderByCreatedAtDesc(
                        requestId, QuotationStatus.APPROVED)
                .orElseThrow(() -> ApiException.badRequest(
                        "No approved quotation found for this request"));

        BigDecimal finalAmount = quotation.getTotalAmount();
        int amountInPaise = finalAmount.multiply(BigDecimal.valueOf(100)).intValueExact();

        Order rzpOrder = razorpayService.createOrder(amountInPaise,
                "final_" + requestId + "_" + System.currentTimeMillis());

        String razorpayOrderId = rzpOrder.get("id");

        User user = userRepository.findById(userId).orElseThrow();

        Payment payment = Payment.builder()
                .user(user)
                .request(request)
                .garage(request.getGarage())
                .type(PaymentType.FINAL_SERVICE_PAYMENT)
                .amount(finalAmount)
                .razorpayOrderId(razorpayOrderId)
                .status(PaymentStatus.CREATED)
                .metadata("{\"quotationId\":" + quotation.getId() + "}")
                .build();

        // Advance request to FINAL_PAYMENT_PENDING if not already there
        if (request.getStatus() == RequestStatus.QUOTATION_APPROVED) {
            request.addStatusHistory(RequestStatus.FINAL_PAYMENT_PENDING, userId,
                    "Final payment initiated");
            requestRepository.save(request);
        }

        Payment saved = paymentRepository.save(payment);
        log.info("Final order created paymentId={} orderId={} requestId={} amount={}",
                saved.getId(), razorpayOrderId, requestId, finalAmount);

        return CreateOrderResponse.builder()
                .orderId(razorpayOrderId)
                .amount(((Number) rzpOrder.get("amount")).longValue())
                .currency(rzpOrder.get("currency"))
                .paymentId(saved.getId().toString())
                .build();
    }

    // ── Shared idempotent fulfilment ──────────────────────────────────────────

    /**
     * Fulfils a FINAL_SERVICE_PAYMENT.
     * Idempotent: if request is already PAID or beyond, skips.
     * Transitions: FINAL_PAYMENT_PENDING → PAID.
     *
     * @param updatedById may be null when called from webhook
     */
    private void fulfillFinalPayment(Payment payment, Long updatedById) {
        if (payment.getRequest() == null) {
            log.error("fulfillFinalPayment: payment {} has no request — skipping", payment.getId());
            return;
        }
        AssistanceRequest request = requestRepository
                .findById(payment.getRequest().getId())
                .orElse(null);

        if (request == null) {
            log.error("fulfillFinalPayment: request not found for payment {}", payment.getId());
            return;
        }

        // Idempotent guard
        if (request.getStatus() == RequestStatus.PAID
                || request.getStatus() == RequestStatus.CLOSED) {
            log.debug("fulfillFinalPayment: request {} already in status {} — skipping",
                    request.getId(), request.getStatus());
            return;
        }

        request.addStatusHistory(RequestStatus.PAID, updatedById,
                "Final service payment received");
        requestRepository.save(request);

        // Notify both user and garage owner
        notificationService.createNotification(
                payment.getUser().getId(), UserRole.USER,
                NotificationType.PAYMENT_SUCCESSFUL,
                "Payment Successful",
                "Your final payment of ₹" + payment.getAmount() + " was received",
                "/user/requests/" + request.getId());

        Long garageOwnerId = request.getGarage() != null
                && request.getGarage().getOwner() != null
                ? request.getGarage().getOwner().getId() : null;
        if (garageOwnerId != null) {
            notificationService.createNotification(
                    garageOwnerId, UserRole.GARAGE_OWNER,
                    NotificationType.PAYMENT_SUCCESSFUL,
                    "Payment Received",
                    "Customer has completed the final payment of ₹" + payment.getAmount(),
                    "/garage/requests/" + request.getId());
        }

        log.info("fulfillFinalPayment: request {} → PAID", request.getId());
    }

    /**
     * Called from BOTH verifyPayment AND handleWebhookCaptured.
     * Idempotent: if request is already past PAYMENT_PENDING, skips silently.
     * This prevents duplicate request transitions and notifications regardless of
     * which path (frontend verify vs webhook) triggers fulfilment first.
     *
     * @param updatedById may be null when called from webhook (no authenticated user)
     */
    private void fulfillBookingPayment(Payment payment, Long updatedById) {
        if (payment.getRequest() == null) {
            log.error("fulfillBookingPayment: payment {} has no request — skipping", payment.getId());
            return;
        }
        AssistanceRequest request = requestRepository
                .findById(payment.getRequest().getId())
                .orElse(null);

        if (request == null) {
            log.error("fulfillBookingPayment: request not found for payment {}",
                    payment.getId());
            return;
        }

        // Idempotent guard — if already past PAYMENT_PENDING, fulfilment already ran
        if (request.getStatus() != RequestStatus.PAYMENT_PENDING
                && request.getStatus() != RequestStatus.DRAFT) {
            log.debug("fulfillBookingPayment: request {} already in status {} — skipping",
                    request.getId(), request.getStatus());
            return;
        }

        if (request.getGarage() != null) {
            request.addStatusHistory(RequestStatus.GARAGE_SELECTED, updatedById,
                    "Booking fee paid — direct garage request");
            requestRepository.save(request);

            Long garageOwnerId = request.getGarage().getOwner() != null
                    ? request.getGarage().getOwner().getId() : null;
            if (garageOwnerId != null) {
                notificationService.createNotification(
                        garageOwnerId, UserRole.GARAGE_OWNER,
                        NotificationType.REQUEST_CREATED,
                        "New Request Received",
                        "You have received a new assistance request",
                        "/garage/requests/" + request.getId());
                // Real-time: request:new to garage owner — mirrors MERN emitToUser
                realTimeEventService.emitToUser(garageOwnerId, "request:new",
                        java.util.Map.of("requestId", request.getId()));
            }
        } else {
            request.addStatusHistory(RequestStatus.BROADCASTED, updatedById,
                    "Booking fee paid — broadcasting to eligible garages");
            requestRepository.save(request);
            log.info("Request {} BROADCASTED — garage poll will surface it via geo-feed",
                    request.getId());
        }

        // Real-time: payment:success to the user — always, regardless of broadcast/direct
        // Mirrors MERN paymentController.ts: emitToUser(userId, 'payment:success', ...)
        if (payment.getUser() != null) {
            realTimeEventService.emitToUser(payment.getUser().getId(),
                    "payment:success", java.util.Map.of("requestId", request.getId()));
        }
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
