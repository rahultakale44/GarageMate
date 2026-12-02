package com.garagemate.api.domain.payment;

import com.garagemate.api.common.ApiResponse;
import com.garagemate.api.domain.payment.dto.*;
import com.garagemate.api.security.UserPrincipal;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;

/**
 * Payment endpoints — mirrors Node.js paymentRoutes.ts exactly.
 *
 * PUBLIC (no auth — Razorpay calls it directly):
 *   POST /api/payments/webhook
 *
 * USER:
 *   POST /api/payments/create-booking-order
 *   POST /api/payments/create-final-order   (PENDING QUOTATION MODULE)
 *   POST /api/payments/verify
 *   GET  /api/payments/my
 *   POST /api/payments/demo/create-order    (demo mode only)
 *   POST /api/payments/demo/confirm         (demo mode only)
 *
 * GARAGE_OWNER:
 *   GET  /api/payments/garage
 *
 * ANY (ownership-checked in service):
 *   GET  /api/payments/{id}
 *
 * NOTE: webhook already added to SecurityConfig.permitAll().
 */
@Slf4j
@RestController
@RequestMapping("/api/payments")
@RequiredArgsConstructor
public class PaymentController {

    private final PaymentService paymentService;

    // ── POST /api/payments/webhook ────────────────────────────────────────────

    /**
     * Razorpay webhook — no JWT authentication.
     * Raw request body is read manually to preserve the exact bytes
     * that Razorpay signed. Never reserialize JSON before HMAC.
     * Returns 200 always on signature failure (Razorpay retries on non-200),
     * but logs the rejection. Returns 400 for missing signature header.
     */
    @PostMapping("/webhook")
    public ResponseEntity<ApiResponse<Void>> handleWebhook(
            HttpServletRequest servletRequest) {

        String signature = servletRequest.getHeader("x-razorpay-signature");
        if (signature == null || signature.isBlank()) {
            log.warn("Webhook received without X-Razorpay-Signature header");
            return ResponseEntity.badRequest()
                    .body(ApiResponse.error("Missing signature"));
        }

        // Read raw body bytes — do NOT use @RequestBody (Jackson would parse it)
        String rawBody;
        try {
            rawBody = new String(
                    servletRequest.getInputStream().readAllBytes(),
                    StandardCharsets.UTF_8);
        } catch (IOException e) {
            log.error("Failed to read webhook body: {}", e.getMessage());
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                    .body(ApiResponse.error("Failed to read request body"));
        }

        paymentService.handleWebhook(rawBody, signature);
        return ResponseEntity.ok(ApiResponse.success(null));
    }

    // ── POST /api/payments/create-booking-order ───────────────────────────────

    @PostMapping("/create-booking-order")
    @PreAuthorize("hasRole('USER')")
    public ResponseEntity<ApiResponse<CreateOrderResponse>> createBookingOrder(
            @AuthenticationPrincipal UserPrincipal principal,
            @Valid @RequestBody CreateBookingOrderRequest req) {

        CreateOrderResponse data = paymentService.createBookingOrder(
                principal.getUserId(), req.requestId());
        return ResponseEntity.ok(ApiResponse.success(data));
    }

    // ── POST /api/payments/create-final-order ─────────────────────────────────

    /**
     * PENDING: requires Quotation module.
     * Endpoint contract is preserved — returns 503 until Quotation is available.
     */
    @PostMapping("/create-final-order")
    @PreAuthorize("hasRole('USER')")
    public ResponseEntity<ApiResponse<CreateOrderResponse>> createFinalOrder(
            @AuthenticationPrincipal UserPrincipal principal,
            @Valid @RequestBody CreateBookingOrderRequest req) {

        CreateOrderResponse data = paymentService.createFinalOrder(
                principal.getUserId(), req.requestId());
        return ResponseEntity.ok(ApiResponse.success(data));
    }

    // ── POST /api/payments/verify ─────────────────────────────────────────────

    @PostMapping("/verify")
    @PreAuthorize("hasRole('USER')")
    public ResponseEntity<ApiResponse<PaymentDto>> verifyPayment(
            @AuthenticationPrincipal UserPrincipal principal,
            @Valid @RequestBody VerifyPaymentRequest req) {

        PaymentDto dto = paymentService.verifyPayment(principal.getUserId(), req);
        return ResponseEntity.ok(ApiResponse.success("Payment verified successfully", dto));
    }

    // ── GET /api/payments/my ──────────────────────────────────────────────────

    @GetMapping("/my")
    @PreAuthorize("hasRole('USER')")
    public ResponseEntity<ApiResponse<List<PaymentDto>>> getMyPayments(
            @AuthenticationPrincipal UserPrincipal principal) {

        List<PaymentDto> dtos = paymentService.getMyPayments(principal.getUserId());
        return ResponseEntity.ok(ApiResponse.success(dtos));
    }

    // ── GET /api/payments/garage ──────────────────────────────────────────────

    @GetMapping("/garage")
    @PreAuthorize("hasRole('GARAGE_OWNER')")
    public ResponseEntity<ApiResponse<GaragePaymentSummaryDto>> getGaragePayments(
            @AuthenticationPrincipal UserPrincipal principal) {

        GaragePaymentSummaryDto data = paymentService.getGaragePayments(
                principal.getUserId());
        return ResponseEntity.ok(ApiResponse.success(data));
    }

    // ── POST /api/payments/demo/create-order ──────────────────────────────────

    @PostMapping("/demo/create-order")
    @PreAuthorize("hasRole('USER')")
    public ResponseEntity<ApiResponse<CreateOrderResponse>> createDemoOrder(
            @AuthenticationPrincipal UserPrincipal principal,
            @Valid @RequestBody CreateBookingOrderRequest req) {

        CreateOrderResponse data = paymentService.createDemoBookingOrder(
                principal.getUserId(), req.requestId());
        return ResponseEntity.ok(ApiResponse.success(data));
    }

    // ── POST /api/payments/demo/confirm ───────────────────────────────────────

    @PostMapping("/demo/confirm")
    @PreAuthorize("hasRole('USER')")
    public ResponseEntity<ApiResponse<PaymentDto>> confirmDemoPayment(
            @AuthenticationPrincipal UserPrincipal principal,
            @Valid @RequestBody ConfirmDemoRequest req) {

        PaymentDto dto = paymentService.confirmDemoPayment(
                principal.getUserId(), req.paymentDbId());
        return ResponseEntity.ok(ApiResponse.success(
                "Demo payment confirmed. Booking created successfully.", dto));
    }

    // ── GET /api/payments/{id} ────────────────────────────────────────────────

    @GetMapping("/{id}")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<ApiResponse<PaymentDto>> getPayment(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable Long id) {

        PaymentDto dto = paymentService.getPayment(
                id, principal.getUserId(), principal.getRole().name());
        return ResponseEntity.ok(ApiResponse.success(dto));
    }
}
