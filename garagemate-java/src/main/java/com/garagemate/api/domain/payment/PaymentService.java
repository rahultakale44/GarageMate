package com.garagemate.api.domain.payment;

import com.garagemate.api.common.AppConstants;
import com.garagemate.api.domain.garage.Garage;
import com.garagemate.api.domain.garage.GarageRepository;
import com.garagemate.api.domain.notification.NotificationService;
import com.garagemate.api.domain.notification.NotificationType;
import com.garagemate.api.domain.payment.dto.*;
import com.garagemate.api.domain.request.AssistanceRequest;
import com.garagemate.api.domain.request.AssistanceRequestRepository;
import com.garagemate.api.domain.request.RequestStatus;
import com.garagemate.api.domain.user.User;
import com.garagemate.api.domain.user.UserRepository;
import com.garagemate.api.domain.user.UserRole;
import com.garagemate.api.exception.ApiException;
import com.garagemate.api.integration.razorpay.RazorpayService;
import com.razorpay.Order;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

/**
 * PaymentService — mirrors Node.js paymentController.ts.
 *
 * Booking-fee workflow (FULLY IMPLEMENTED):
 *   POST /api/payments/create-booking-order
 *   POST /api/payments/verify
 *   POST /api/payments/webhook
 *   POST /api/payments/demo/create-order
 *   POST /api/payments/demo/confirm
 *   GET  /api/payments/my
 *   GET  /api/payments/garage
 *   GET  /api/payments/{id}
 *
 * Final-service-payment workflow (ARCHITECTURE PRESERVED, PENDING QUOTATION MODULE):
 *   POST /api/payments/create-final-order
 *   Requires QuotationRepository — deferred to Quotation module delivery.
 *
 * Key improvements over original MERN implementation:
 *   - Duplicate-order prevention includes CREATED status (MERN gap fixed).
 *   - verifyPayment checks stored razorpayOrderId matches submitted orderId
 *     (prevents cross-order spoofing — MERN did not check this).
 *   - Webhook event idempotency: already-SUCCESS payments are never downgraded.
 *   - Demo-mode controlled exclusively by server-side app.demo-mode property.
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

    @Value("${app.demo-mode:false}")
    private boolean demoMode;

    // Statuses that block a new payment order for the same request+type.
    // INTENTIONAL IMPROVEMENT: includes CREATED (MERN only blocks SUCCESS/PENDING,
    // which allowed multiple Razorpay orders if the first stayed in CREATED state).
    private static final List<PaymentStatus> BLOCKING_STATUSES =
            List.of(PaymentStatus.CREATED, PaymentStatus.PENDING, PaymentStatus.SUCCESS,
                    PaymentStatus.DEMO_PAID);

    // ── POST /api/payments/create-booking-order ───────────────────────────────

    /**
     * Creates a Razorpay order for the ₹99 booking fee.
     * Amount is ALWAYS read from request.bookingFee — never from the frontend.
     * Prevents duplicate active orders with CREATED/PENDING/SUCCESS check.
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

        // Duplicate prevention — includes CREATED to fix MERN gap
        if (paymentRepository.existsByRequestIdAndTypeAndStatusIn(
                requestId, PaymentType.BOOKING_FEE, BLOCKING_STATUSES)) {
            throw ApiException.badRequest("Payment already exists for this request");
        }

        User user = userRepository.findById(userId).orElseThrow();

        BigDecimal bookingFee = request.getBookingFee();
        int amountInPaise = bookingFee.multiply(BigDecimal.valueOf(100))
                .intValueExact();  // exact conversion; fails if fractional paise

        // Create Razorpay order
        Order rzpOrder = razorpayService.createOrder(amountInPaise,
                "booking_" + requestId + "_" + System.currentTimeMillis());

        String razorpayOrderId = rzpOrder.get("id");

        // Persist payment record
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
     * Security steps:
     * 1. Locate payment by DB ID + userId (prevents cross-user access).
     * 2. Verify stored razorpayOrderId == submitted orderId (prevents cross-order spoofing).
     * 3. Verify HMAC-SHA256(orderId|paymentId, KEY_SECRET).
     * 4. Reject duplicate verification (already SUCCESS).
     * 5. Persist razorpayPaymentId + signature + SUCCESS.
     * 6. Transition request status (GARAGE_SELECTED or BROADCASTED).
     * 7. Send notifications.
     *
     * NOTE: Razorpay Standard Checkout with payment_capture=1 auto-captures.
     * Signature verification is the authoritative proof for Standard Checkout.
     * Signature is HMAC-SHA256(orderId + "|" + paymentId, KEY_SECRET) — only
     * Razorpay can produce this for a real captured payment.
     */
    @Transactional
    public PaymentDto verifyPayment(Long userId, VerifyPaymentRequest req) {
        Long paymentDbId = parseLongId(req.paymentDbId(), "paymentDbId");

        Payment payment = paymentRepository.findByIdAndUserId(paymentDbId, userId)
                .orElseThrow(() -> ApiException.notFound("Payment not found"));

        // Verify stored orderId matches submitted orderId (cross-order spoofing guard)
        if (!req.orderId().equals(payment.getRazorpayOrderId())) {
            log.warn("Order ID mismatch: submitted={} stored={}",
                    req.orderId(), payment.getRazorpayOrderId());
            throw ApiException.badRequest("Invalid payment details");
        }

        // Reject duplicate verification
        if (payment.getStatus() == PaymentStatus.SUCCESS
                || payment.getStatus() == PaymentStatus.DEMO_PAID) {
            throw ApiException.badRequest("Payment already verified");
        }

        // Verify HMAC-SHA256 signature
        if (!razorpayService.verifySignature(
                req.orderId(), req.paymentId(), req.signature())) {
            payment.setStatus(PaymentStatus.FAILED);
            payment.setFailureReason("Invalid signature");
            paymentRepository.save(payment);
            throw ApiException.badRequest("Invalid payment signature");
        }

        // Mark payment SUCCESS and persist Razorpay IDs
        payment.setRazorpayPaymentId(req.paymentId());
        payment.setRazorpaySignature(req.signature());
        payment.setStatus(PaymentStatus.SUCCESS);
        paymentRepository.save(payment);

        // Transition request and send notifications
        fulfillBookingPayment(payment, userId);

        log.info("Payment verified paymentId={} requestId={}",
                payment.getId(), payment.getRequest().getId());
        return PaymentDto.from(payment);
    }

    // ── POST /api/payments/webhook ────────────────────────────────────────────

    /**
     * Handles Razorpay webhook events.
     *
     * IMPORTANT: rawBody must be the exact bytes received from Razorpay.
     * Do NOT deserialize-then-reserialize before calling this method.
     *
     * Idempotency:
     *   payment.captured → only transitions CREATED/PENDING → SUCCESS; already-SUCCESS skipped.
     *   payment.failed   → only transitions CREATED/PENDING → FAILED; already-SUCCESS protected.
     */
    public void handleWebhook(String rawBody, String razorpaySignature) {
        // 1. Verify webhook signature FIRST — before parsing any payload
        if (!razorpayService.verifyWebhookSignature(rawBody, razorpaySignature)) {
            throw ApiException.badRequest("Invalid webhook signature");
        }

        // 2. Parse event (only after verified)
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

        switch (event) {
            case "payment.captured" -> handleWebhookCaptured(razorpayPaymentId, razorpayOrderId);
            case "payment.failed"   -> handleWebhookFailed(
                    razorpayOrderId, paymentEntity.optString("error_description"));
            default -> log.debug("Unhandled Razorpay webhook event: {}", event);
        }
    }

    @Transactional
    protected void handleWebhookCaptured(String razorpayPaymentId, String razorpayOrderId) {
        // Locate payment by paymentId first, then by orderId
        Payment payment = paymentRepository.findByRazorpayPaymentId(razorpayPaymentId)
                .or(() -> paymentRepository.findByRazorpayOrderId(razorpayOrderId))
                .orElse(null);

        if (payment == null) {
            log.warn("Webhook payment.captured: no matching payment for paymentId={} orderId={}",
                    razorpayPaymentId, razorpayOrderId);
            return;
        }

        // Idempotent: skip if already SUCCESS
        if (payment.getStatus() == PaymentStatus.SUCCESS) {
            log.debug("Webhook payment.captured: payment {} already SUCCESS — skipping",
                    payment.getId());
            return;
        }

        // Only update if in a non-terminal state
        if (payment.getStatus() == PaymentStatus.CREATED
                || payment.getStatus() == PaymentStatus.PENDING) {
            payment.setStatus(PaymentStatus.SUCCESS);
            if (razorpayPaymentId != null && !razorpayPaymentId.isBlank()) {
                payment.setRazorpayPaymentId(razorpayPaymentId);
            }
            paymentRepository.save(payment);
            log.info("Webhook payment.captured: payment {} → SUCCESS", payment.getId());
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
        log.info("Webhook payment.failed: payment {} → FAILED, reason={}",
                payment.getId(), reason);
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

        // Allow DRAFT (transitions to PAYMENT_PENDING) or PAYMENT_PENDING
        if (request.getStatus() != RequestStatus.PAYMENT_PENDING
                && request.getStatus() != RequestStatus.DRAFT) {
            throw ApiException.badRequest(
                    "Payment already completed or request invalid");
        }

        // Duplicate prevention
        if (paymentRepository.existsByRequestIdAndTypeAndStatusIn(
                requestId, PaymentType.DEMO_BOOKING_FEE,
                List.of(PaymentStatus.SUCCESS, PaymentStatus.DEMO_PAID,
                        PaymentStatus.PENDING, PaymentStatus.CREATED))) {
            throw ApiException.badRequest("Payment already exists for this request");
        }

        // Advance DRAFT → PAYMENT_PENDING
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

        // Idempotent
        if (payment.getStatus() == PaymentStatus.DEMO_PAID) {
            throw ApiException.badRequest("Demo payment already confirmed");
        }

        payment.setStatus(PaymentStatus.DEMO_PAID);
        payment.setRazorpayPaymentId("demo_pay_" + System.currentTimeMillis());
        paymentRepository.save(payment);

        // Transition request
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
     * Garage earnings — SUCCESS and DEMO_PAID, mirroring the original:
     *   Payment.find({ garageId, status: { $in: [SUCCESS, DEMO_PAID] } })
     * totalEarnings is the sum of amounts for those payments.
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

        return GaragePaymentSummaryDto.builder()
                .payments(payments.stream().map(PaymentDto::from).toList())
                .totalEarnings(total)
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

    // ── POST /api/payments/create-final-order (PENDING QUOTATION MODULE) ─────

    /**
     * Final service payment — PENDING delivery of the Java Quotation module.
     *
     * Required contract (from original Node.js):
     *   Body: { requestId }
     *   Finds approved Quotation for the request.
     *   Amount = quotation.totalAmount (server-side, never from frontend).
     *   Creates Razorpay order and Payment record (FINAL_SERVICE_PAYMENT).
     *
     * This method will be completed when QuotationRepository is available.
     * Throws 503 until then to give a clear error rather than a silent gap.
     *
     * @see com.garagemate.api.domain.quotation.QuotationRepository (not yet created)
     */
    public CreateOrderResponse createFinalOrder(Long userId, String requestIdStr) {
        throw ApiException.internal(
                "Final service payment is not yet available — Quotation module required");
    }

    // ── Shared request-transition helper ──────────────────────────────────────

    /**
     * Called after both live booking-fee verification and demo confirmation.
     * Mirrors the original Node.js verifyPayment BOOKING_FEE branch exactly:
     *   - If request.garageId set → GARAGE_SELECTED + notify garage (REQUEST_CREATED)
     *   - If no garageId → BROADCASTED + notify nearby garages (REQUEST_BROADCASTED)
     *
     * Idempotent: if the request is already past PAYMENT_PENDING (e.g. webhook
     * already transitioned it), skips the transition to avoid double-processing.
     */
    private void fulfillBookingPayment(Payment payment, Long updatedById) {
        AssistanceRequest request = requestRepository
                .findById(payment.getRequest().getId())
                .orElse(null);

        if (request == null) {
            log.error("fulfillBookingPayment: request not found for payment {}",
                    payment.getId());
            return;
        }

        // Idempotent guard — webhook may have already transitioned the request
        if (request.getStatus() != RequestStatus.PAYMENT_PENDING
                && request.getStatus() != RequestStatus.DRAFT) {
            log.debug("fulfillBookingPayment: request {} already in status {} — skipping",
                    request.getId(), request.getStatus());
            return;
        }

        if (request.getGarage() != null) {
            // Direct garage request
            request.addStatusHistory(RequestStatus.GARAGE_SELECTED, updatedById,
                    "Booking fee paid — direct garage request");
            requestRepository.save(request);

            // Notify garage owner
            Long garageOwnerId = request.getGarage().getOwner() != null
                    ? request.getGarage().getOwner().getId() : null;
            if (garageOwnerId != null) {
                notificationService.createNotification(
                        garageOwnerId, UserRole.GARAGE_OWNER,
                        NotificationType.REQUEST_CREATED,
                        "New Request Received",
                        "You have received a new assistance request",
                        "/garage/requests/" + request.getId());
            }
        } else {
            // Broadcast
            request.addStatusHistory(RequestStatus.BROADCASTED, updatedById,
                    "Booking fee paid — broadcasting to eligible garages");
            requestRepository.save(request);

            // The original notifies nearby garages here via MongoDB $near.
            // In Java, the geo-feed query is in GarageRepository.findNearbyIds.
            // Nearby garage notification is deferred to Phase 5 (STOMP) since
            // garages poll GET /api/requests/garage which applies the geo-filter.
            // This matches the agreed architecture where geo-based notifications
            // are deferred alongside STOMP real-time events.
            log.info("Request {} BROADCASTED — garage poll will surface it via geo-feed",
                    request.getId());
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
