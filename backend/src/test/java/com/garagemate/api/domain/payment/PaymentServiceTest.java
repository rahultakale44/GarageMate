package com.garagemate.api.domain.payment;

import com.garagemate.api.domain.garage.Garage;
import com.garagemate.api.domain.garage.GarageRepository;
import com.garagemate.api.domain.notification.NotificationService;
import com.garagemate.api.domain.payment.dto.*;
import com.garagemate.api.domain.request.AssistanceRequest;
import com.garagemate.api.domain.request.AssistanceRequestRepository;
import com.garagemate.api.domain.request.IssueCategory;
import com.garagemate.api.domain.request.RequestStatus;
import com.garagemate.api.domain.request.Urgency;
import com.garagemate.api.domain.user.User;
import com.garagemate.api.domain.user.UserRepository;
import com.garagemate.api.domain.user.UserRole;
import com.garagemate.api.exception.ApiException;
import com.garagemate.api.integration.razorpay.RazorpayService;
import com.razorpay.Order;
import org.json.JSONObject;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
@DisplayName("PaymentService")
class PaymentServiceTest {

    @Mock private PaymentRepository           paymentRepository;
    @Mock private AssistanceRequestRepository requestRepository;
    @Mock private GarageRepository            garageRepository;
    @Mock private UserRepository              userRepository;
    @Mock private RazorpayService             razorpayService;
    @Mock private NotificationService         notificationService;
    @Mock private com.garagemate.api.websocket.RealTimeEventService realTimeEventService;

    @InjectMocks private PaymentService svc;

    private User user;
    private User garageOwner;
    private Garage garage;
    private AssistanceRequest paymentPendingRequest;
    private AssistanceRequest broadcastRequest;
    private Payment createdPayment;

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
        garage.setName("Test Garage");
        garage.setPhone("9876543210");
        garage.setAddress("123 Street");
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

        paymentPendingRequest = new AssistanceRequest();
        paymentPendingRequest.setId(100L);
        paymentPendingRequest.setUser(user);
        paymentPendingRequest.setGarage(garage);
        paymentPendingRequest.setIssueCategory(IssueCategory.TYRE_PUNCTURE);
        paymentPendingRequest.setIssueDescription("Flat tyre");
        paymentPendingRequest.setLatitude(new BigDecimal("12.9716"));
        paymentPendingRequest.setLongitude(new BigDecimal("77.5946"));
        paymentPendingRequest.setAddress("Test Location");
        paymentPendingRequest.setStatus(RequestStatus.PAYMENT_PENDING);
        paymentPendingRequest.setUrgency(Urgency.MEDIUM);
        paymentPendingRequest.setBookingFee(new BigDecimal("99.00"));
        paymentPendingRequest.setIssueImages(new ArrayList<>());
        paymentPendingRequest.setStatusHistory(new ArrayList<>());

        broadcastRequest = new AssistanceRequest();
        broadcastRequest.setId(101L);
        broadcastRequest.setUser(user);
        broadcastRequest.setGarage(null);
        broadcastRequest.setIssueCategory(IssueCategory.DEAD_BATTERY);
        broadcastRequest.setIssueDescription("Battery dead");
        broadcastRequest.setLatitude(new BigDecimal("12.9716"));
        broadcastRequest.setLongitude(new BigDecimal("77.5946"));
        broadcastRequest.setAddress("Road");
        broadcastRequest.setStatus(RequestStatus.PAYMENT_PENDING);
        broadcastRequest.setUrgency(Urgency.HIGH);
        broadcastRequest.setBookingFee(new BigDecimal("99.00"));
        broadcastRequest.setIssueImages(new ArrayList<>());
        broadcastRequest.setStatusHistory(new ArrayList<>());

        createdPayment = new Payment();
        createdPayment.setId(300L);
        createdPayment.setUser(user);
        createdPayment.setRequest(paymentPendingRequest);
        createdPayment.setGarage(garage);
        createdPayment.setType(PaymentType.BOOKING_FEE);
        createdPayment.setAmount(new BigDecimal("99.00"));
        createdPayment.setRazorpayOrderId("order_test123");
        createdPayment.setStatus(PaymentStatus.CREATED);
    }

    // Helper to build a mock Razorpay payment entity
    private com.razorpay.Payment mockRzpPayment(String status, String orderId, int amountPaise) {
        try {
            JSONObject json = new JSONObject()
                    .put("id", "pay_xyz")
                    .put("status", status)
                    .put("order_id", orderId)
                    .put("amount", amountPaise)
                    .put("currency", "INR");
            return new com.razorpay.Payment(json);
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    // ── createBookingOrder ────────────────────────────────────────────────────

    @Nested @DisplayName("createBookingOrder")
    class CreateBookingOrder {

        @Test @DisplayName("creates Razorpay order and Payment record")
        void createsOrderAndPayment() throws Exception {
            given(requestRepository.findByIdAndUserId(100L, 1L))
                    .willReturn(Optional.of(paymentPendingRequest));
            given(paymentRepository.findActiveByRequestIdAndType(100L, PaymentType.BOOKING_FEE))
                    .willReturn(Optional.empty());
            lenient().when(userRepository.findById(1L)).thenReturn(Optional.of(user));

            Order mockOrder = new Order(new JSONObject()
                    .put("id", "order_xyz").put("amount", 9900).put("currency", "INR"));
            given(razorpayService.createOrder(eq(9900), any())).willReturn(mockOrder);
            given(paymentRepository.save(any())).willAnswer(inv -> {
                Payment p = inv.getArgument(0); p.setId(300L); return p; });

            CreateOrderResponse resp = svc.createBookingOrder(1L, "100");

            assertThat(resp.getOrderId()).isEqualTo("order_xyz");
            assertThat(resp.getAmount()).isEqualTo(9900L);
            assertThat(resp.getPaymentId()).isEqualTo("300");
        }

        @Test @DisplayName("reuses CREATED payment on checkout dismiss (retry)")
        void reusesCreatedPaymentOnRetry() {
            given(requestRepository.findByIdAndUserId(100L, 1L))
                    .willReturn(Optional.of(paymentPendingRequest));
            given(paymentRepository.findActiveByRequestIdAndType(100L, PaymentType.BOOKING_FEE))
                    .willReturn(Optional.of(createdPayment));

            CreateOrderResponse resp = svc.createBookingOrder(1L, "100");

            // Returns existing order — no new Razorpay order created
            assertThat(resp.getOrderId()).isEqualTo("order_test123");
            assertThat(resp.getPaymentId()).isEqualTo("300");
            verify(razorpayService, never()).createOrder(anyInt(), any());
        }

        @Test @DisplayName("failed payment does not block a legitimate retry (FAILED excluded)")
        void failedPaymentAllowsRetry() throws Exception {
            // A FAILED payment is NOT in BLOCKING_STATUSES — findActive returns empty
            given(requestRepository.findByIdAndUserId(100L, 1L))
                    .willReturn(Optional.of(paymentPendingRequest));
            given(paymentRepository.findActiveByRequestIdAndType(100L, PaymentType.BOOKING_FEE))
                    .willReturn(Optional.empty()); // FAILED excluded from query
            lenient().when(userRepository.findById(1L)).thenReturn(Optional.of(user));

            Order mockOrder = new Order(new JSONObject()
                    .put("id", "order_new").put("amount", 9900).put("currency", "INR"));
            given(razorpayService.createOrder(eq(9900), any())).willReturn(mockOrder);
            given(paymentRepository.save(any())).willAnswer(inv -> {
                Payment p = inv.getArgument(0); p.setId(301L); return p; });

            CreateOrderResponse resp = svc.createBookingOrder(1L, "100");
            assertThat(resp.getOrderId()).isEqualTo("order_new");
        }

        @Test @DisplayName("throws 400 when request not in PAYMENT_PENDING")
        void wrongStatus() {
            paymentPendingRequest.setStatus(RequestStatus.DRAFT);
            given(requestRepository.findByIdAndUserId(100L, 1L))
                    .willReturn(Optional.of(paymentPendingRequest));
            assertThatThrownBy(() -> svc.createBookingOrder(1L, "100"))
                    .isInstanceOf(ApiException.class);
        }

        @Test @DisplayName("amount always from request.bookingFee, not frontend")
        void amountFromServer() throws Exception {
            paymentPendingRequest.setBookingFee(new BigDecimal("150.00"));
            given(requestRepository.findByIdAndUserId(100L, 1L))
                    .willReturn(Optional.of(paymentPendingRequest));
            given(paymentRepository.findActiveByRequestIdAndType(any(), any()))
                    .willReturn(Optional.empty());
            lenient().when(userRepository.findById(1L)).thenReturn(Optional.of(user));

            Order mockOrder = new Order(new JSONObject()
                    .put("id", "order_abc").put("amount", 15000).put("currency", "INR"));
            given(razorpayService.createOrder(eq(15000), any())).willReturn(mockOrder);
            given(paymentRepository.save(any())).willAnswer(inv -> {
                Payment p = inv.getArgument(0); p.setId(301L); return p; });

            svc.createBookingOrder(1L, "100");
            verify(razorpayService).createOrder(eq(15000), any()); // 150 × 100
        }
    }

    // ── verifyPayment ─────────────────────────────────────────────────────────

    @Nested @DisplayName("verifyPayment")
    class VerifyPaymentTests {

        @Test @DisplayName("valid signature + captured: marks SUCCESS and transitions request")
        void capturedPaymentSucceeds() {
            given(paymentRepository.findByIdAndUserId(300L, 1L))
                    .willReturn(Optional.of(createdPayment));
            given(razorpayService.verifySignature("order_test123", "pay_xyz", "sig123"))
                    .willReturn(true);
            given(razorpayService.fetchPayment("pay_xyz"))
                    .willReturn(mockRzpPayment("captured", "order_test123", 9900));
            given(paymentRepository.save(any())).willAnswer(inv -> inv.getArgument(0));
            given(requestRepository.findById(100L)).willReturn(Optional.of(paymentPendingRequest));
            given(requestRepository.save(any())).willAnswer(inv -> inv.getArgument(0));

            PaymentDto dto = svc.verifyPayment(1L, new VerifyPaymentRequest(
                    "order_test123", "pay_xyz", "sig123", "300"));

            assertThat(dto.getStatus()).isEqualTo(PaymentStatus.SUCCESS);
            assertThat(paymentPendingRequest.getStatus())
                    .isEqualTo(RequestStatus.GARAGE_SELECTED);
        }

        @Test @DisplayName("valid signature + NOT captured (authorized): rejects, no status mutation")
        void authorizedButNotCapturedRejected() {
            given(paymentRepository.findByIdAndUserId(300L, 1L))
                    .willReturn(Optional.of(createdPayment));
            given(razorpayService.verifySignature(any(), any(), any())).willReturn(true);
            given(razorpayService.fetchPayment("pay_xyz"))
                    .willReturn(mockRzpPayment("authorized", "order_test123", 9900));

            assertThatThrownBy(() -> svc.verifyPayment(1L, new VerifyPaymentRequest(
                    "order_test123", "pay_xyz", "sig123", "300")))
                    .isInstanceOf(ApiException.class)
                    .hasMessageContaining("authorized");

            // Status must NOT be mutated
            assertThat(createdPayment.getStatus()).isEqualTo(PaymentStatus.CREATED);
            verify(paymentRepository, never()).save(any());
        }

        @Test @DisplayName("invalid signature: returns 400 and DOES NOT mutate payment status")
        void invalidSignatureNoMutation() {
            given(paymentRepository.findByIdAndUserId(300L, 1L))
                    .willReturn(Optional.of(createdPayment));
            given(razorpayService.verifySignature(any(), any(), any())).willReturn(false);

            assertThatThrownBy(() -> svc.verifyPayment(1L, new VerifyPaymentRequest(
                    "order_test123", "pay_xyz", "badsig", "300")))
                    .isInstanceOf(ApiException.class)
                    .hasMessageContaining("Invalid payment signature");

            // CRITICAL: status must remain CREATED, NOT set to FAILED
            assertThat(createdPayment.getStatus()).isEqualTo(PaymentStatus.CREATED);
            verify(paymentRepository, never()).save(any());
        }

        @Test @DisplayName("mismatched orderId: rejected (cross-order spoofing guard)")
        void orderIdMismatch() {
            given(paymentRepository.findByIdAndUserId(300L, 1L))
                    .willReturn(Optional.of(createdPayment));

            assertThatThrownBy(() -> svc.verifyPayment(1L, new VerifyPaymentRequest(
                    "order_WRONG", "pay_xyz", "sig", "300")))
                    .isInstanceOf(ApiException.class)
                    .hasMessageContaining("Invalid payment details");

            verify(paymentRepository, never()).save(any());
        }

        @Test @DisplayName("Razorpay API fetch failure: returns 503, payment status unchanged")
        void razorpayFetchFailure() {
            given(paymentRepository.findByIdAndUserId(300L, 1L))
                    .willReturn(Optional.of(createdPayment));
            given(razorpayService.verifySignature(any(), any(), any())).willReturn(true);
            given(razorpayService.fetchPayment(any())).willReturn(null); // API down

            assertThatThrownBy(() -> svc.verifyPayment(1L, new VerifyPaymentRequest(
                    "order_test123", "pay_xyz", "sig", "300")))
                    .isInstanceOf(ApiException.class)
                    .satisfies(ex -> {
                        ApiException apiEx = (ApiException) ex;
                        assertThat(apiEx.getStatus().value()).isEqualTo(503);
                        assertThat(apiEx.getMessage()).contains("unavailable");
                    });

            assertThat(createdPayment.getStatus()).isEqualTo(PaymentStatus.CREATED);
            verify(paymentRepository, never()).save(any());
        }

        @Test @DisplayName("mismatched amount in Razorpay response: rejected")
        void amountMismatch() {
            given(paymentRepository.findByIdAndUserId(300L, 1L))
                    .willReturn(Optional.of(createdPayment));
            given(razorpayService.verifySignature(any(), any(), any())).willReturn(true);
            // Razorpay says 100 paise, but we expect 9900
            given(razorpayService.fetchPayment("pay_xyz"))
                    .willReturn(mockRzpPayment("captured", "order_test123", 100));

            assertThatThrownBy(() -> svc.verifyPayment(1L, new VerifyPaymentRequest(
                    "order_test123", "pay_xyz", "sig", "300")))
                    .isInstanceOf(ApiException.class)
                    .hasMessageContaining("amount mismatch");

            assertThat(createdPayment.getStatus()).isEqualTo(PaymentStatus.CREATED);
        }

        @Test @DisplayName("duplicate verification: idempotent — returns current state")
        void duplicateVerification() {
            createdPayment.setStatus(PaymentStatus.SUCCESS);
            given(paymentRepository.findByIdAndUserId(300L, 1L))
                    .willReturn(Optional.of(createdPayment));

            PaymentDto dto = svc.verifyPayment(1L, new VerifyPaymentRequest(
                    "order_test123", "pay_xyz", "sig", "300"));

            assertThat(dto.getStatus()).isEqualTo(PaymentStatus.SUCCESS);
            verify(razorpayService, never()).verifySignature(any(), any(), any());
        }

        @Test @DisplayName("broadcast request → BROADCASTED, and payment:success still emitted to user")
        void broadcastTransition() {
            createdPayment.setRequest(broadcastRequest);
            createdPayment.setGarage(null);
            given(paymentRepository.findByIdAndUserId(300L, 1L))
                    .willReturn(Optional.of(createdPayment));
            given(razorpayService.verifySignature(any(), any(), any())).willReturn(true);
            given(razorpayService.fetchPayment(any()))
                    .willReturn(mockRzpPayment("captured", "order_test123", 9900));
            given(paymentRepository.save(any())).willAnswer(inv -> inv.getArgument(0));
            given(requestRepository.findById(101L)).willReturn(Optional.of(broadcastRequest));
            given(requestRepository.save(any())).willAnswer(inv -> inv.getArgument(0));

            svc.verifyPayment(1L, new VerifyPaymentRequest(
                    "order_test123", "pay_xyz", "sig", "300"));

            assertThat(broadcastRequest.getStatus()).isEqualTo(RequestStatus.BROADCASTED);

            // payment:success must still reach the user even when no garage is assigned
            verify(realTimeEventService).emitToUser(
                    eq(1L), eq("payment:success"), any());
        }
    }

    // ── handleWebhook ─────────────────────────────────────────────────────────

    @Nested @DisplayName("handleWebhook")
    class HandleWebhookTests {

        private final String capturedEvent = """
            {"event":"payment.captured","payload":{"payment":{"entity":
            {"id":"pay_live123","order_id":"order_test123"}}}}
            """;
        private final String failedEvent = """
            {"event":"payment.failed","payload":{"payment":{"entity":
            {"id":"pay_live456","order_id":"order_test123",
             "error_description":"Insufficient funds"}}}}
            """;

        @Test @DisplayName("invalid signature → 400, no processing")
        void invalidSignature() {
            given(razorpayService.verifyWebhookSignature(any(), eq("bad_sig")))
                    .willReturn(false);
            assertThatThrownBy(() -> svc.handleWebhook(capturedEvent, "bad_sig"))
                    .isInstanceOf(ApiException.class);
        }

        @Test @DisplayName("payment.captured → SUCCESS + fulfilment triggered (webhook-first)")
        void webhookArrivesBefore_verifyPayment() {
            given(razorpayService.verifyWebhookSignature(capturedEvent, "sig_valid"))
                    .willReturn(true);
            given(paymentRepository.findByRazorpayPaymentId("pay_live123"))
                    .willReturn(Optional.of(createdPayment));
            given(paymentRepository.save(any())).willAnswer(inv -> inv.getArgument(0));
            given(requestRepository.findById(100L))
                    .willReturn(Optional.of(paymentPendingRequest));
            given(requestRepository.save(any())).willAnswer(inv -> inv.getArgument(0));

            svc.handleWebhook(capturedEvent, "sig_valid");

            assertThat(createdPayment.getStatus()).isEqualTo(PaymentStatus.SUCCESS);
            // Request must be transitioned
            assertThat(paymentPendingRequest.getStatus())
                    .isEqualTo(RequestStatus.GARAGE_SELECTED);
        }

        @Test @DisplayName("verifyPayment runs first: webhook captured is idempotent — no duplicate fulfilment")
        void verifyPayment_RunsFirst_WebhookIdempotent() {
            createdPayment.setStatus(PaymentStatus.SUCCESS);
            // Request already past PAYMENT_PENDING (verify ran first)
            paymentPendingRequest.setStatus(RequestStatus.GARAGE_SELECTED);

            given(razorpayService.verifyWebhookSignature(capturedEvent, "sig_valid"))
                    .willReturn(true);
            given(paymentRepository.findByRazorpayPaymentId("pay_live123"))
                    .willReturn(Optional.of(createdPayment));

            svc.handleWebhook(capturedEvent, "sig_valid");

            // save must NOT be called — already SUCCESS
            verify(paymentRepository, never()).save(any());
            // No duplicate notification or request transition
            verify(requestRepository, never()).save(any());
        }

        @Test @DisplayName("duplicate captured webhook: idempotent — no double fulfilment")
        void duplicateCapturedWebhook() {
            createdPayment.setStatus(PaymentStatus.SUCCESS);
            given(razorpayService.verifyWebhookSignature(capturedEvent, "sig_valid"))
                    .willReturn(true);
            given(paymentRepository.findByRazorpayPaymentId("pay_live123"))
                    .willReturn(Optional.of(createdPayment));

            svc.handleWebhook(capturedEvent, "sig_valid");

            verify(paymentRepository, never()).save(any());
        }

        @Test @DisplayName("payment.failed → FAILED with reason")
        void failedEvent() {
            given(razorpayService.verifyWebhookSignature(failedEvent, "sig_valid"))
                    .willReturn(true);
            lenient().when(paymentRepository.findByRazorpayPaymentId(any()))
                    .thenReturn(Optional.empty());
            given(paymentRepository.findByRazorpayOrderId("order_test123"))
                    .willReturn(Optional.of(createdPayment));
            given(paymentRepository.save(any())).willAnswer(inv -> inv.getArgument(0));

            svc.handleWebhook(failedEvent, "sig_valid");

            assertThat(createdPayment.getStatus()).isEqualTo(PaymentStatus.FAILED);
            assertThat(createdPayment.getFailureReason()).contains("Insufficient funds");
        }

        @Test @DisplayName("late failed webhook CANNOT downgrade a SUCCESS payment")
        void lateFailedAfterCaptured() {
            createdPayment.setStatus(PaymentStatus.SUCCESS);
            given(razorpayService.verifyWebhookSignature(failedEvent, "sig_valid"))
                    .willReturn(true);
            lenient().when(paymentRepository.findByRazorpayPaymentId(any()))
                    .thenReturn(Optional.empty());
            given(paymentRepository.findByRazorpayOrderId("order_test123"))
                    .willReturn(Optional.of(createdPayment));

            svc.handleWebhook(failedEvent, "sig_valid");

            assertThat(createdPayment.getStatus()).isEqualTo(PaymentStatus.SUCCESS);
            verify(paymentRepository, never()).save(any());
        }

        @Test @DisplayName("unknown order in webhook: no-op, no exception")
        void unknownOrder() {
            given(razorpayService.verifyWebhookSignature(failedEvent, "sig_valid"))
                    .willReturn(true);
            lenient().when(paymentRepository.findByRazorpayPaymentId(any()))
                    .thenReturn(Optional.empty());
            given(paymentRepository.findByRazorpayOrderId(any()))
                    .willReturn(Optional.empty());

            svc.handleWebhook(failedEvent, "sig_valid");
            verify(paymentRepository, never()).save(any());
        }
    }

    // ── demo payments ─────────────────────────────────────────────────────────

    @Nested @DisplayName("Demo payments")
    class DemoPaymentTests {

        @BeforeEach
        void enableDemo() { ReflectionTestUtils.setField(svc, "demoMode", true); }

        @Test @DisplayName("demo mode disabled → 403")
        void demoDisabled() {
            ReflectionTestUtils.setField(svc, "demoMode", false);
            assertThatThrownBy(() -> svc.createDemoBookingOrder(1L, "100"))
                    .isInstanceOf(ApiException.class).hasMessageContaining("demo mode");
        }

        @Test @DisplayName("createDemoBookingOrder: success")
        void createsDemoOrder() {
            paymentPendingRequest.setStatus(RequestStatus.DRAFT);
            given(requestRepository.findByIdAndUserId(100L, 1L))
                    .willReturn(Optional.of(paymentPendingRequest));
            given(paymentRepository.existsByRequestIdAndTypeAndStatusIn(
                    any(), any(), anyList())).willReturn(false);
            given(userRepository.findById(1L)).willReturn(Optional.of(user));
            given(requestRepository.save(any())).willAnswer(inv -> inv.getArgument(0));
            given(paymentRepository.save(any())).willAnswer(inv -> {
                Payment p = inv.getArgument(0); p.setId(400L); return p; });

            CreateOrderResponse resp = svc.createDemoBookingOrder(1L, "100");

            assertThat(resp.getIsDemoMode()).isTrue();
            assertThat(paymentPendingRequest.getStatus())
                    .isEqualTo(RequestStatus.PAYMENT_PENDING);
        }

        @Test @DisplayName("confirmDemoPayment: DEMO_PAID + direct garage → GARAGE_SELECTED")
        void confirmDemoDirectGarage() {
            Payment demoPayment = new Payment();
            demoPayment.setId(400L);
            demoPayment.setUser(user);
            demoPayment.setRequest(paymentPendingRequest);
            demoPayment.setGarage(garage);
            demoPayment.setType(PaymentType.DEMO_BOOKING_FEE);
            demoPayment.setAmount(new BigDecimal("99.00"));
            demoPayment.setStatus(PaymentStatus.CREATED);
            demoPayment.setRazorpayOrderId("demo_order_xxx");
            demoPayment.setMetadata("{\"isDemoPayment\":true}");

            given(paymentRepository.findByIdAndUserId(400L, 1L))
                    .willReturn(Optional.of(demoPayment));
            given(paymentRepository.save(any())).willAnswer(inv -> inv.getArgument(0));
            given(requestRepository.findById(100L))
                    .willReturn(Optional.of(paymentPendingRequest));
            given(requestRepository.save(any())).willAnswer(inv -> inv.getArgument(0));

            PaymentDto dto = svc.confirmDemoPayment(1L, "400");

            assertThat(dto.getStatus()).isEqualTo(PaymentStatus.DEMO_PAID);
            assertThat(paymentPendingRequest.getStatus())
                    .isEqualTo(RequestStatus.GARAGE_SELECTED);
        }

        @Test @DisplayName("confirmDemoPayment: duplicate → 400")
        void confirmDemoDuplicate() {
            Payment demoPaid = new Payment();
            demoPaid.setId(400L); demoPaid.setUser(user);
            demoPaid.setType(PaymentType.DEMO_BOOKING_FEE);
            demoPaid.setStatus(PaymentStatus.DEMO_PAID);
            given(paymentRepository.findByIdAndUserId(400L, 1L))
                    .willReturn(Optional.of(demoPaid));

            assertThatThrownBy(() -> svc.confirmDemoPayment(1L, "400"))
                    .isInstanceOf(ApiException.class).hasMessageContaining("already confirmed");
        }
    }

    // ── Garage earnings ───────────────────────────────────────────────────────

    @Nested @DisplayName("Garage earnings")
    class GarageEarningsTests {

        @Test @DisplayName("totalEarnings includes SUCCESS + DEMO_PAID; realEarnings SUCCESS only")
        void earningsSeparation() {
            Payment realP = new Payment();
            realP.setId(301L); realP.setAmount(new BigDecimal("99.00"));
            realP.setStatus(PaymentStatus.SUCCESS); realP.setType(PaymentType.BOOKING_FEE);
            realP.setUser(user); realP.setRequest(paymentPendingRequest);

            Payment demoP = new Payment();
            demoP.setId(302L); demoP.setAmount(new BigDecimal("99.00"));
            demoP.setStatus(PaymentStatus.DEMO_PAID); demoP.setType(PaymentType.DEMO_BOOKING_FEE);
            demoP.setUser(user); demoP.setRequest(paymentPendingRequest);

            given(garageRepository.findByOwnerId(2L)).willReturn(Optional.of(garage));
            given(paymentRepository.findByGarageIdAndStatusInOrderByCreatedAtDesc(
                    eq(20L), anyList())).willReturn(List.of(realP, demoP));

            GaragePaymentSummaryDto summary = svc.getGaragePayments(2L);

            // totalEarnings preserves original MERN contract (SUCCESS + DEMO_PAID)
            assertThat(summary.getTotalEarnings()).isEqualByComparingTo("198.00");
            // realEarnings shows only actual revenue
            assertThat(summary.getRealEarnings()).isEqualByComparingTo("99.00");
            assertThat(summary.getPayments()).hasSize(2);
        }

        @Test @DisplayName("demo payments excluded from realEarnings")
        void demoExcludedFromReal() {
            Payment demoP = new Payment();
            demoP.setId(302L); demoP.setAmount(new BigDecimal("99.00"));
            demoP.setStatus(PaymentStatus.DEMO_PAID);
            demoP.setType(PaymentType.DEMO_BOOKING_FEE);
            demoP.setUser(user); demoP.setRequest(paymentPendingRequest);

            given(garageRepository.findByOwnerId(2L)).willReturn(Optional.of(garage));
            given(paymentRepository.findByGarageIdAndStatusInOrderByCreatedAtDesc(
                    eq(20L), anyList())).willReturn(List.of(demoP));

            GaragePaymentSummaryDto summary = svc.getGaragePayments(2L);

            assertThat(summary.getTotalEarnings()).isEqualByComparingTo("99.00");
            assertThat(summary.getRealEarnings()).isEqualByComparingTo("0.00");
        }
    }

    // ── Other ─────────────────────────────────────────────────────────────────

    @Test @DisplayName("getMyPayments returns only caller's payments")
    void getMyPayments() {
        given(paymentRepository.findByUserIdOrderByCreatedAtDesc(1L))
                .willReturn(List.of(createdPayment));
        assertThat(svc.getMyPayments(1L)).hasSize(1);
    }

    @Test @DisplayName("getPayment: unrelated user → 403")
    void getPaymentUnrelated() {
        given(paymentRepository.findById(300L)).willReturn(Optional.of(createdPayment));
        given(garageRepository.findByOwnerId(5L)).willReturn(Optional.empty());

        assertThatThrownBy(() -> svc.getPayment(300L, 5L, "USER"))
                .isInstanceOf(ApiException.class).hasMessageContaining("Access denied");
    }
}
