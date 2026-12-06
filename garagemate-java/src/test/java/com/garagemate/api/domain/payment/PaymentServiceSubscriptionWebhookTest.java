package com.garagemate.api.domain.payment;

import com.garagemate.api.domain.garage.Garage;
import com.garagemate.api.domain.garage.GarageRepository;
import com.garagemate.api.domain.notification.NotificationService;
import com.garagemate.api.domain.quotation.QuotationRepository;
import com.garagemate.api.domain.request.AssistanceRequest;
import com.garagemate.api.domain.request.AssistanceRequestRepository;
import com.garagemate.api.domain.request.IssueCategory;
import com.garagemate.api.domain.request.RequestStatus;
import com.garagemate.api.domain.request.Urgency;
import com.garagemate.api.domain.subscription.SubscriptionService;
import com.garagemate.api.domain.user.User;
import com.garagemate.api.domain.user.UserRepository;
import com.garagemate.api.domain.user.UserRole;
import com.garagemate.api.exception.ApiException;
import com.garagemate.api.integration.razorpay.RazorpayService;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Optional;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.*;

/**
 * Tests for PaymentService webhook routing specifically for SUBSCRIPTION_PAYMENT.
 *
 * Tests the actual PaymentService.handleWebhook() and handleWebhookCaptured() entry
 * points, not just SubscriptionService.activateByOrderId() in isolation.
 *
 * Key invariants verified:
 * - SUBSCRIPTION_PAYMENT captured → calls subscriptionService.activateByOrderId()
 * - SUBSCRIPTION_PAYMENT does NOT trigger fulfillBookingPayment
 * - SUBSCRIPTION_PAYMENT does NOT trigger fulfillFinalPayment
 * - BOOKING_FEE captured still triggers fulfillBookingPayment (no regression)
 * - FINAL_SERVICE_PAYMENT captured still triggers fulfillFinalPayment (no regression)
 * - Duplicate captured webhooks are idempotent (Payment already SUCCESS → skip)
 * - Invalid webhook signatures are rejected before any subscription activation
 * - Missing order ID → no-op, no exception
 */
@ExtendWith(MockitoExtension.class)
@DisplayName("PaymentService — Subscription Payment webhook routing")
class PaymentServiceSubscriptionWebhookTest {

    @Mock private PaymentRepository           paymentRepository;
    @Mock private AssistanceRequestRepository requestRepository;
    @Mock private GarageRepository            garageRepository;
    @Mock private UserRepository              userRepository;
    @Mock private RazorpayService             razorpayService;
    @Mock private NotificationService         notificationService;
    @Mock private QuotationRepository         quotationRepository;
    @Mock private SubscriptionService         subscriptionService;
    @Mock private com.garagemate.api.websocket.RealTimeEventService realTimeEventService;

    @InjectMocks private PaymentService svc;

    private User user;
    private User garageOwner;
    private Garage garage;
    private AssistanceRequest request;

    // ── Webhook event JSON strings ────────────────────────────────────────────

    private static final String CAPTURED_EVENT_SUB = """
            {"event":"payment.captured","payload":{"payment":{"entity":
            {"id":"pay_sub_abc","order_id":"order_sub_xyz","amount":19900,"currency":"INR"}}}}
            """;

    private static final String CAPTURED_EVENT_BOOKING = """
            {"event":"payment.captured","payload":{"payment":{"entity":
            {"id":"pay_booking_abc","order_id":"order_booking_xyz","amount":9900,"currency":"INR"}}}}
            """;

    private static final String FAILED_EVENT_SUB = """
            {"event":"payment.failed","payload":{"payment":{"entity":
            {"id":"pay_sub_failed","order_id":"order_sub_xyz",
             "error_description":"Payment declined"}}}}
            """;

    private static final String CAPTURED_NO_ORDER = """
            {"event":"payment.captured","payload":{"payment":{"entity":
            {"id":"pay_unknown","order_id":"order_nonexistent"}}}}
            """;

    @BeforeEach
    void setUp() {
        ReflectionTestUtils.setField(svc, "demoMode", false);

        user = User.builder().id(1L).name("Alice")
                .email("alice@test.com").role(UserRole.USER).build();
        garageOwner = User.builder().id(2L).name("Owner")
                .email("owner@test.com").role(UserRole.GARAGE_OWNER).build();

        garage = new Garage();
        garage.setId(20L);
        garage.setOwner(garageOwner);
        garage.setName("Quick Fix");
        garage.setPhone("9876543210");
        garage.setAddress("123 Main St");
        garage.setCity("Mumbai");
        garage.setState("Maharashtra");
        garage.setPincode("400001");
        garage.setLatitude(new BigDecimal("12.9716"));
        garage.setLongitude(new BigDecimal("77.5946"));
        garage.setServiceRadius(10);
        garage.setVerificationStatus(
                com.garagemate.api.domain.garage.VerificationStatus.APPROVED);
        garage.setAvailable(true);
        garage.setRating(BigDecimal.ZERO);
        garage.setReviewCount(0);
        garage.setVisitingCharge(new BigDecimal("99.00"));
        garage.setServices(new ArrayList<>());
        garage.setSupportedVehicleTypes(new ArrayList<>());
        garage.setImages(new ArrayList<>());
        garage.setServicePricing(new ArrayList<>());
        garage.setVerificationHistory(new ArrayList<>());

        request = new AssistanceRequest();
        request.setId(100L);
        request.setUser(user);
        request.setGarage(garage);
        request.setIssueCategory(IssueCategory.TYRE_PUNCTURE);
        request.setIssueDescription("Flat tyre");
        request.setLatitude(new BigDecimal("12.9716"));
        request.setLongitude(new BigDecimal("77.5946"));
        request.setAddress("Test Location");
        request.setStatus(RequestStatus.PAYMENT_PENDING);
        request.setUrgency(Urgency.MEDIUM);
        request.setBookingFee(new BigDecimal("99.00"));
        request.setIssueImages(new ArrayList<>());
        request.setStatusHistory(new ArrayList<>());
    }

    // ── SUBSCRIPTION_PAYMENT webhook routing ──────────────────────────────────

    @Nested @DisplayName("SUBSCRIPTION_PAYMENT captured webhook")
    class SubscriptionPaymentCapture {

        @Test @DisplayName("calls subscriptionService.activateByOrderId() with correct orderId")
        void callsActivateByOrderId() {
            Payment subPayment = buildSubPayment(PaymentStatus.CREATED);

            given(razorpayService.verifyWebhookSignature(CAPTURED_EVENT_SUB, "sig_valid"))
                    .willReturn(true);
            given(paymentRepository.findByRazorpayPaymentId("pay_sub_abc"))
                    .willReturn(Optional.of(subPayment));
            given(paymentRepository.save(any())).willReturn(subPayment);

            svc.handleWebhook(CAPTURED_EVENT_SUB, "sig_valid");

            // Must call activateByOrderId with the correct orderId
            verify(subscriptionService).activateByOrderId("order_sub_xyz");
        }

        @Test @DisplayName("SUBSCRIPTION_PAYMENT does NOT trigger fulfillBookingPayment")
        void doesNotCallFulfillBookingPayment() {
            Payment subPayment = buildSubPayment(PaymentStatus.CREATED);

            given(razorpayService.verifyWebhookSignature(CAPTURED_EVENT_SUB, "sig_valid"))
                    .willReturn(true);
            given(paymentRepository.findByRazorpayPaymentId("pay_sub_abc"))
                    .willReturn(Optional.of(subPayment));
            given(paymentRepository.save(any())).willReturn(subPayment);

            svc.handleWebhook(CAPTURED_EVENT_SUB, "sig_valid");

            // requestRepository.findById must NEVER be called — booking fulfilment skipped
            verify(requestRepository, never()).findById(any());
            verify(requestRepository, never()).save(any());
        }

        @Test @DisplayName("SUBSCRIPTION_PAYMENT does NOT trigger fulfillFinalPayment")
        void doesNotCallFulfillFinalPayment() {
            Payment subPayment = buildSubPayment(PaymentStatus.CREATED);

            given(razorpayService.verifyWebhookSignature(CAPTURED_EVENT_SUB, "sig_valid"))
                    .willReturn(true);
            given(paymentRepository.findByRazorpayPaymentId("pay_sub_abc"))
                    .willReturn(Optional.of(subPayment));
            given(paymentRepository.save(any())).willReturn(subPayment);

            svc.handleWebhook(CAPTURED_EVENT_SUB, "sig_valid");

            // quotationRepository must NEVER be touched (final-payment path)
            verify(quotationRepository, never()).findFirstByRequestIdAndStatusOrderByCreatedAtDesc(
                    any(), any());
            verify(requestRepository, never()).findById(any());
        }

        @Test @DisplayName("duplicate captured webhook: payment already SUCCESS → skips subscription activation")
        void duplicateCapturedWebhookIsIdempotent() {
            Payment alreadySuccess = buildSubPayment(PaymentStatus.SUCCESS);

            given(razorpayService.verifyWebhookSignature(CAPTURED_EVENT_SUB, "sig_valid"))
                    .willReturn(true);
            given(paymentRepository.findByRazorpayPaymentId("pay_sub_abc"))
                    .willReturn(Optional.of(alreadySuccess));

            svc.handleWebhook(CAPTURED_EVENT_SUB, "sig_valid");

            // Already SUCCESS — no save, no activateByOrderId
            verify(paymentRepository, never()).save(any());
            verify(subscriptionService, never()).activateByOrderId(any());
        }

        @Test @DisplayName("invalid webhook signature → rejected before any subscription activation")
        void invalidSignatureRejectBeforeActivation() {
            given(razorpayService.verifyWebhookSignature(CAPTURED_EVENT_SUB, "bad_sig"))
                    .willReturn(false);

            assertThatThrownBy(() -> svc.handleWebhook(CAPTURED_EVENT_SUB, "bad_sig"))
                    .isInstanceOf(ApiException.class);

            // No subscription activation must have happened
            verify(subscriptionService, never()).activateByOrderId(any());
            verify(paymentRepository, never()).findByRazorpayPaymentId(any());
        }

        @Test @DisplayName("unknown order ID in captured webhook → no-op, no exception")
        void unknownOrderIdNoOp() {
            given(razorpayService.verifyWebhookSignature(CAPTURED_NO_ORDER, "sig_valid"))
                    .willReturn(true);
            // Both lookup paths return empty
            given(paymentRepository.findByRazorpayPaymentId("pay_unknown"))
                    .willReturn(Optional.empty());
            given(paymentRepository.findByRazorpayOrderId("order_nonexistent"))
                    .willReturn(Optional.empty());

            // Must not throw, must not activate subscription
            assertThatCode(() -> svc.handleWebhook(CAPTURED_NO_ORDER, "sig_valid"))
                    .doesNotThrowAnyException();
            verify(subscriptionService, never()).activateByOrderId(any());
        }

        @Test @DisplayName("SUBSCRIPTION_PAYMENT marked SUCCESS on captured webhook")
        void markedSuccessOnCapture() {
            Payment subPayment = buildSubPayment(PaymentStatus.CREATED);

            given(razorpayService.verifyWebhookSignature(CAPTURED_EVENT_SUB, "sig_valid"))
                    .willReturn(true);
            given(paymentRepository.findByRazorpayPaymentId("pay_sub_abc"))
                    .willReturn(Optional.of(subPayment));
            given(paymentRepository.save(any())).willAnswer(inv -> inv.getArgument(0));

            svc.handleWebhook(CAPTURED_EVENT_SUB, "sig_valid");

            verify(paymentRepository).save(argThat(p ->
                    p.getStatus() == PaymentStatus.SUCCESS
                    && "pay_sub_abc".equals(p.getRazorpayPaymentId())));
        }
    }

    // ── BOOKING_FEE webhook regression ────────────────────────────────────────

    @Nested @DisplayName("BOOKING_FEE webhook — no regression")
    class BookingFeeWebhookRegression {

        @Test @DisplayName("BOOKING_FEE captured still calls fulfillBookingPayment, NOT activateByOrderId")
        void bookingFeeCallsFulfillBooking() {
            Payment bookingPayment = buildBookingPayment(PaymentStatus.CREATED);

            given(razorpayService.verifyWebhookSignature(CAPTURED_EVENT_BOOKING, "sig_valid"))
                    .willReturn(true);
            given(paymentRepository.findByRazorpayPaymentId("pay_booking_abc"))
                    .willReturn(Optional.of(bookingPayment));
            given(paymentRepository.save(any())).willAnswer(inv -> inv.getArgument(0));
            given(requestRepository.findById(100L)).willReturn(Optional.of(request));
            given(requestRepository.save(any())).willAnswer(inv -> inv.getArgument(0));

            svc.handleWebhook(CAPTURED_EVENT_BOOKING, "sig_valid");

            // Booking path: request must be saved with new status
            verify(requestRepository).findById(100L);
            verify(requestRepository).save(any());
            // subscriptionService must NOT be called
            verify(subscriptionService, never()).activateByOrderId(any());
        }
    }

    // ── FINAL_SERVICE_PAYMENT webhook regression ──────────────────────────────

    @Nested @DisplayName("FINAL_SERVICE_PAYMENT webhook — no regression")
    class FinalPaymentWebhookRegression {

        private static final String CAPTURED_FINAL = """
                {"event":"payment.captured","payload":{"payment":{"entity":
                {"id":"pay_final_abc","order_id":"order_final_xyz"}}}}
                """;

        @Test @DisplayName("FINAL_SERVICE_PAYMENT captured does NOT call activateByOrderId")
        void finalPaymentDoesNotCallActivate() {
            Payment finalPayment = new Payment();
            finalPayment.setId(500L);
            finalPayment.setUser(user);
            finalPayment.setRequest(request);
            finalPayment.setGarage(garage);
            finalPayment.setType(PaymentType.FINAL_SERVICE_PAYMENT);
            finalPayment.setAmount(new BigDecimal("2099.00"));
            finalPayment.setRazorpayOrderId("order_final_xyz");
            finalPayment.setStatus(PaymentStatus.CREATED);

            // Set request to FINAL_PAYMENT_PENDING so fulfillFinalPayment guard passes
            request.setStatus(RequestStatus.FINAL_PAYMENT_PENDING);

            given(razorpayService.verifyWebhookSignature(CAPTURED_FINAL, "sig_valid"))
                    .willReturn(true);
            given(paymentRepository.findByRazorpayPaymentId("pay_final_abc"))
                    .willReturn(Optional.of(finalPayment));
            given(paymentRepository.save(any())).willAnswer(inv -> inv.getArgument(0));
            given(requestRepository.findById(100L)).willReturn(Optional.of(request));
            given(requestRepository.save(any())).willAnswer(inv -> inv.getArgument(0));

            svc.handleWebhook(CAPTURED_FINAL, "sig_valid");

            // Final payment path — subscriptionService must NOT be called
            verify(subscriptionService, never()).activateByOrderId(any());
            // But request must be transitioned to PAID
            verify(requestRepository).save(argThat(r ->
                    r.getStatus() == RequestStatus.PAID));
        }
    }

    // ── SUBSCRIPTION_PAYMENT failed webhook ───────────────────────────────────

    @Nested @DisplayName("SUBSCRIPTION_PAYMENT failed webhook")
    class SubscriptionPaymentFailed {

        @Test @DisplayName("failed subscription payment → Payment marked FAILED, no activation")
        void failedSubPaymentMarksFailed() {
            Payment subPayment = buildSubPayment(PaymentStatus.CREATED);

            given(razorpayService.verifyWebhookSignature(FAILED_EVENT_SUB, "sig_valid"))
                    .willReturn(true);
            lenient().when(paymentRepository.findByRazorpayPaymentId(any()))
                    .thenReturn(Optional.empty());
            given(paymentRepository.findByRazorpayOrderId("order_sub_xyz"))
                    .willReturn(Optional.of(subPayment));
            given(paymentRepository.save(any())).willAnswer(inv -> inv.getArgument(0));

            svc.handleWebhook(FAILED_EVENT_SUB, "sig_valid");

            verify(paymentRepository).save(argThat(p ->
                    p.getStatus() == PaymentStatus.FAILED));
            // Subscription must NOT be activated
            verify(subscriptionService, never()).activateByOrderId(any());
        }

        @Test @DisplayName("failed webhook on already-SUCCESS subscription payment → no downgrade")
        void noDowngradeIfSuccess() {
            Payment successPay = buildSubPayment(PaymentStatus.SUCCESS);

            given(razorpayService.verifyWebhookSignature(FAILED_EVENT_SUB, "sig_valid"))
                    .willReturn(true);
            lenient().when(paymentRepository.findByRazorpayPaymentId(any()))
                    .thenReturn(Optional.empty());
            given(paymentRepository.findByRazorpayOrderId("order_sub_xyz"))
                    .willReturn(Optional.of(successPay));

            svc.handleWebhook(FAILED_EVENT_SUB, "sig_valid");

            // Must NOT save (no downgrade)
            verify(paymentRepository, never()).save(any());
            verify(subscriptionService, never()).activateByOrderId(any());
        }
    }

    // ── Helpers ────────────────────────────────────────────────────────────────

    private Payment buildSubPayment(PaymentStatus status) {
        Payment p = new Payment();
        p.setId(400L);
        p.setUser(user);
        p.setType(PaymentType.SUBSCRIPTION_PAYMENT);
        p.setAmount(new BigDecimal("199.00"));
        p.setRazorpayOrderId("order_sub_xyz");
        p.setStatus(status);
        return p;
    }

    private Payment buildBookingPayment(PaymentStatus status) {
        Payment p = new Payment();
        p.setId(300L);
        p.setUser(user);
        p.setRequest(request);
        p.setGarage(garage);
        p.setType(PaymentType.BOOKING_FEE);
        p.setAmount(new BigDecimal("99.00"));
        p.setRazorpayOrderId("order_booking_xyz");
        p.setStatus(status);
        return p;
    }

    // ── Identity and amount/currency consistency checks ───────────────────────

    /**
     * Directly exercises handleWebhookCaptured() with precise control over
     * paymentId, orderId, amount (paise) and currency.
     *
     * Covers all 13 required scenarios from Phase 2i.4:
     *  1.  Both IDs match + correct amount + INR → activates exactly once
     *  2.  paymentId matches but orderId mismatches → no activation
     *  3.  orderId matches but paymentId mismatches → no activation
     *  4.  orderId-fallback hit but stored paymentId ≠ event paymentId → no activation
     *  5.  Both IDs match but amount wrong → no activation
     *  6a. Amount is 0 (subscription) → no activation (strict mode)
     *  6b. Amount is -1 / negative (subscription) → no activation (strict mode)
     *  7.  Currency is blank (subscription) → no activation (strict mode)
     *  8.  Currency is not INR (subscription) → no activation
     *  9.  Duplicate captured event (already SUCCESS) → idempotent no-op
     * 10.  Invalid webhook signature → rejected before processing (via handleWebhook)
     * 11.  BOOKING_FEE with consistent data → no activateByOrderId (regression)
     * 12.  FINAL_SERVICE_PAYMENT with consistent data → no activateByOrderId (regression)
     * 13.  Valid event activates exactly once
     */
    @Nested @DisplayName("Identity and amount/currency consistency (handleWebhookCaptured)")
    class ConsistencyChecks {

        // Test 1 — all matching, activates exactly once ───────────────────────

        @Test @DisplayName("1. matching paymentId + orderId + amount + INR → activates subscription")
        void allMatchingActivatesSubscription() {
            Payment sub = buildSubPayment(PaymentStatus.CREATED);
            given(paymentRepository.findByRazorpayPaymentId("pay_sub_abc"))
                    .willReturn(Optional.of(sub));
            given(paymentRepository.save(any())).willReturn(sub);

            svc.handleWebhookCaptured("pay_sub_abc", "order_sub_xyz", 19900, "INR");

            verify(subscriptionService).activateByOrderId("order_sub_xyz");
            verify(paymentRepository).save(argThat(p -> p.getStatus() == PaymentStatus.SUCCESS));
        }

        // Test 2 — paymentId hit, orderId mismatches ──────────────────────────

        @Test @DisplayName("2. paymentId matches but orderId differs → no activation, no save")
        void paymentIdMatchButOrderIdMismatch() {
            Payment sub = buildSubPayment(PaymentStatus.CREATED);
            // sub has stored razorpayOrderId = "order_sub_xyz"
            given(paymentRepository.findByRazorpayPaymentId("pay_sub_abc"))
                    .willReturn(Optional.of(sub));

            svc.handleWebhookCaptured("pay_sub_abc", "order_DIFFERENT", 19900, "INR");

            verify(paymentRepository, never()).save(any());
            verify(subscriptionService, never()).activateByOrderId(any());
        }

        // Test 3 — orderId hit, event paymentId mismatches the stored paymentId ─

        @Test @DisplayName("3. orderId matches but stored paymentId ≠ event paymentId → no activation")
        void orderIdMatchButStoredPaymentIdMismatch() {
            // Build a payment that ALREADY has a razorpayPaymentId stored
            // (set by a previous capture or verifyPayment call for a different payment)
            Payment sub = buildSubPayment(PaymentStatus.CREATED);
            sub.setRazorpayPaymentId("pay_ALREADY_CAPTURED");  // stored ≠ event

            // paymentId lookup misses (event's paymentId not in DB)
            given(paymentRepository.findByRazorpayPaymentId("pay_sub_abc"))
                    .willReturn(Optional.empty());
            // orderId fallback hits — but stored paymentId differs
            given(paymentRepository.findByRazorpayOrderId("order_sub_xyz"))
                    .willReturn(Optional.of(sub));

            svc.handleWebhookCaptured("pay_sub_abc", "order_sub_xyz", 19900, "INR");

            verify(paymentRepository, never()).save(any());
            verify(subscriptionService, never()).activateByOrderId(any());
        }

        // Test 4 — orderId fallback hit, stored paymentId absent (normal first-capture) ─

        @Test @DisplayName("4. orderId-fallback hit, stored paymentId null (normal first capture) → activates")
        void orderIdFallbackWithNullStoredPaymentId() {
            Payment sub = buildSubPayment(PaymentStatus.CREATED);
            // razorpayPaymentId is null — never been captured before
            sub.setRazorpayPaymentId(null);

            given(paymentRepository.findByRazorpayPaymentId("pay_sub_abc"))
                    .willReturn(Optional.empty());
            given(paymentRepository.findByRazorpayOrderId("order_sub_xyz"))
                    .willReturn(Optional.of(sub));
            given(paymentRepository.save(any())).willReturn(sub);

            svc.handleWebhookCaptured("pay_sub_abc", "order_sub_xyz", 19900, "INR");

            // Stored paymentId is null → no mismatch → should activate
            verify(subscriptionService).activateByOrderId("order_sub_xyz");
        }

        // Test 5 — amount mismatch ─────────────────────────────────────────────

        @Test @DisplayName("5. correct IDs but event amount wrong → no activation, no save")
        void amountMismatchNoActivation() {
            Payment sub = buildSubPayment(PaymentStatus.CREATED); // 199.00 INR = 19900 paise
            given(paymentRepository.findByRazorpayPaymentId("pay_sub_abc"))
                    .willReturn(Optional.of(sub));

            svc.handleWebhookCaptured("pay_sub_abc", "order_sub_xyz", 100, "INR");

            verify(paymentRepository, never()).save(any());
            verify(subscriptionService, never()).activateByOrderId(any());
        }

        // Test 6a — amount = 0 (subscription strict mode) ─────────────────────

        @Test @DisplayName("6a. amount = 0 for SUBSCRIPTION_PAYMENT → rejected (strict)")
        void zeroAmountSubscriptionRejected() {
            Payment sub = buildSubPayment(PaymentStatus.CREATED);
            given(paymentRepository.findByRazorpayPaymentId("pay_sub_abc"))
                    .willReturn(Optional.of(sub));

            svc.handleWebhookCaptured("pay_sub_abc", "order_sub_xyz", 0, "INR");

            verify(paymentRepository, never()).save(any());
            verify(subscriptionService, never()).activateByOrderId(any());
        }

        // Test 6b — amount negative (subscription strict mode) ────────────────

        @Test @DisplayName("6b. amount = -1 (absent/negative) for SUBSCRIPTION_PAYMENT → rejected (strict)")
        void negativeAmountSubscriptionRejected() {
            Payment sub = buildSubPayment(PaymentStatus.CREATED);
            given(paymentRepository.findByRazorpayPaymentId("pay_sub_abc"))
                    .willReturn(Optional.of(sub));

            svc.handleWebhookCaptured("pay_sub_abc", "order_sub_xyz", -1, "INR");

            verify(paymentRepository, never()).save(any());
            verify(subscriptionService, never()).activateByOrderId(any());
        }

        // Test 7 — blank currency (subscription strict mode) ──────────────────

        @Test @DisplayName("7. blank currency for SUBSCRIPTION_PAYMENT → rejected (strict)")
        void blankCurrencySubscriptionRejected() {
            Payment sub = buildSubPayment(PaymentStatus.CREATED);
            given(paymentRepository.findByRazorpayPaymentId("pay_sub_abc"))
                    .willReturn(Optional.of(sub));

            svc.handleWebhookCaptured("pay_sub_abc", "order_sub_xyz", 19900, "");

            verify(paymentRepository, never()).save(any());
            verify(subscriptionService, never()).activateByOrderId(any());
        }

        // Test 8 — non-INR currency ────────────────────────────────────────────

        @Test @DisplayName("8. non-INR currency for SUBSCRIPTION_PAYMENT → rejected")
        void nonInrCurrencyRejected() {
            Payment sub = buildSubPayment(PaymentStatus.CREATED);
            given(paymentRepository.findByRazorpayPaymentId("pay_sub_abc"))
                    .willReturn(Optional.of(sub));

            svc.handleWebhookCaptured("pay_sub_abc", "order_sub_xyz", 19900, "USD");

            verify(paymentRepository, never()).save(any());
            verify(subscriptionService, never()).activateByOrderId(any());
        }

        // Test 9 — duplicate captured event (already SUCCESS) ─────────────────

        @Test @DisplayName("9. duplicate captured event (payment already SUCCESS) → idempotent no-op")
        void duplicateCapturedIdempotent() {
            Payment alreadySuccess = buildSubPayment(PaymentStatus.SUCCESS);
            given(paymentRepository.findByRazorpayPaymentId("pay_sub_abc"))
                    .willReturn(Optional.of(alreadySuccess));

            svc.handleWebhookCaptured("pay_sub_abc", "order_sub_xyz", 19900, "INR");

            verify(paymentRepository, never()).save(any());
            verify(subscriptionService, never()).activateByOrderId(any());
        }

        // Test 10 — invalid webhook signature (via handleWebhook entry point) ──

        @Test @DisplayName("10. invalid webhook signature rejected before any lookup")
        void invalidSignatureRejectedBeforeLookup() {
            given(razorpayService.verifyWebhookSignature(CAPTURED_EVENT_SUB, "bad_sig"))
                    .willReturn(false);

            assertThatThrownBy(() -> svc.handleWebhook(CAPTURED_EVENT_SUB, "bad_sig"))
                    .isInstanceOf(ApiException.class)
                    .hasMessageContaining("signature");

            verify(paymentRepository, never()).findByRazorpayPaymentId(any());
            verify(subscriptionService, never()).activateByOrderId(any());
        }

        // Test 11 — BOOKING_FEE regression ────────────────────────────────────

        @Test @DisplayName("11. BOOKING_FEE consistent IDs+amount → processes, no activateByOrderId")
        void bookingFeeRegressionNoSubscriptionActivation() {
            Payment booking = buildBookingPayment(PaymentStatus.CREATED); // 99.00 INR = 9900 paise
            given(paymentRepository.findByRazorpayPaymentId("pay_booking_abc"))
                    .willReturn(Optional.of(booking));
            given(paymentRepository.save(any())).willAnswer(inv -> inv.getArgument(0));
            given(requestRepository.findById(100L)).willReturn(Optional.of(request));
            given(requestRepository.save(any())).willAnswer(inv -> inv.getArgument(0));

            svc.handleWebhookCaptured("pay_booking_abc", "order_booking_xyz", 9900, "INR");

            verify(subscriptionService, never()).activateByOrderId(any());
            verify(requestRepository).findById(100L);
        }

        // Test 12 — FINAL_SERVICE_PAYMENT regression ──────────────────────────

        @Test @DisplayName("12. FINAL_SERVICE_PAYMENT consistent IDs+amount → processes, no activateByOrderId")
        void finalPaymentRegressionNoSubscriptionActivation() {
            Payment finalPay = new Payment();
            finalPay.setId(500L);
            finalPay.setUser(user);
            finalPay.setRequest(request);
            finalPay.setGarage(garage);
            finalPay.setType(PaymentType.FINAL_SERVICE_PAYMENT);
            finalPay.setAmount(new BigDecimal("2099.00")); // 209900 paise
            finalPay.setRazorpayOrderId("order_final_xyz");
            finalPay.setStatus(PaymentStatus.CREATED);

            request.setStatus(RequestStatus.FINAL_PAYMENT_PENDING);

            given(paymentRepository.findByRazorpayPaymentId("pay_final_abc"))
                    .willReturn(Optional.of(finalPay));
            given(paymentRepository.save(any())).willAnswer(inv -> inv.getArgument(0));
            given(requestRepository.findById(100L)).willReturn(Optional.of(request));
            given(requestRepository.save(any())).willAnswer(inv -> inv.getArgument(0));

            svc.handleWebhookCaptured("pay_final_abc", "order_final_xyz", 209900, "INR");

            verify(subscriptionService, never()).activateByOrderId(any());
            verify(requestRepository).save(argThat(r -> r.getStatus() == RequestStatus.PAID));
        }

        // Test 13 — valid subscription event activates exactly once ────────────

        @Test @DisplayName("13. valid subscription event activates exactly once (not twice)")
        void validSubscriptionActivatesExactlyOnce() {
            Payment sub = buildSubPayment(PaymentStatus.CREATED);
            given(paymentRepository.findByRazorpayPaymentId("pay_sub_abc"))
                    .willReturn(Optional.of(sub));
            given(paymentRepository.save(any())).willReturn(sub);

            svc.handleWebhookCaptured("pay_sub_abc", "order_sub_xyz", 19900, "INR");

            // activateByOrderId must be called exactly once
            verify(subscriptionService, times(1)).activateByOrderId("order_sub_xyz");
            // Payment must be saved exactly once to SUCCESS
            verify(paymentRepository, times(1))
                    .save(argThat(p -> p.getStatus() == PaymentStatus.SUCCESS));
        }
    }
}
