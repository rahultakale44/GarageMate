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
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.*;
import static org.mockito.Mockito.lenient;

@ExtendWith(MockitoExtension.class)
@DisplayName("PaymentService")
class PaymentServiceTest {

    @Mock private PaymentRepository           paymentRepository;
    @Mock private AssistanceRequestRepository requestRepository;
    @Mock private GarageRepository            garageRepository;
    @Mock private UserRepository              userRepository;
    @Mock private RazorpayService             razorpayService;
    @Mock private NotificationService         notificationService;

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

        // Request with direct garage (PAYMENT_PENDING)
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

        // Broadcast request (no garage)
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

    // ── createBookingOrder ────────────────────────────────────────────────────

    @Nested @DisplayName("createBookingOrder")
    class CreateBookingOrder {

        @Test @DisplayName("creates Razorpay order and Payment record")
        void createsOrderAndPayment() throws Exception {
            given(requestRepository.findByIdAndUserId(100L, 1L))
                    .willReturn(Optional.of(paymentPendingRequest));
            given(paymentRepository.existsByRequestIdAndTypeAndStatusIn(
                    eq(100L), eq(PaymentType.BOOKING_FEE), anyList()))
                    .willReturn(false);
            // userRepository.findById is called — user is returned from setUp()
            lenient().when(userRepository.findById(1L)).thenReturn(Optional.of(user));

            Order mockOrder = new Order(new JSONObject()
                    .put("id", "order_xyz")
                    .put("amount", 9900)
                    .put("currency", "INR"));
            given(razorpayService.createOrder(eq(9900), any())).willReturn(mockOrder);
            given(paymentRepository.save(any())).willAnswer(inv -> {
                Payment p = inv.getArgument(0); p.setId(300L); return p; });

            CreateOrderResponse resp = svc.createBookingOrder(1L, "100");

            assertThat(resp.getOrderId()).isEqualTo("order_xyz");
            assertThat(resp.getAmount()).isEqualTo(9900L);
            assertThat(resp.getCurrency()).isEqualTo("INR");
            assertThat(resp.getPaymentId()).isEqualTo("300");
        }

        @Test @DisplayName("amount is always from request.bookingFee, never frontend")
        void amountFromServer() throws Exception {
            paymentPendingRequest.setBookingFee(new BigDecimal("150.00"));
            given(requestRepository.findByIdAndUserId(100L, 1L))
                    .willReturn(Optional.of(paymentPendingRequest));
            given(paymentRepository.existsByRequestIdAndTypeAndStatusIn(
                    any(), any(), anyList())).willReturn(false);
            lenient().when(userRepository.findById(1L)).thenReturn(Optional.of(user));

            Order mockOrder = new Order(new JSONObject()
                    .put("id", "order_abc").put("amount", 15000).put("currency", "INR"));
            given(razorpayService.createOrder(eq(15000), any())).willReturn(mockOrder);
            given(paymentRepository.save(any())).willAnswer(inv -> {
                Payment p = inv.getArgument(0); p.setId(301L); return p; });

            CreateOrderResponse resp = svc.createBookingOrder(1L, "100");
            assertThat(resp.getAmount()).isEqualTo(15000L);  // 150 × 100 paise
            verify(razorpayService).createOrder(eq(15000), any());
        }

        @Test @DisplayName("throws 404 when request not found or wrong user")
        void requestNotFound() {
            given(requestRepository.findByIdAndUserId(100L, 1L))
                    .willReturn(Optional.empty());
            assertThatThrownBy(() -> svc.createBookingOrder(1L, "100"))
                    .isInstanceOf(ApiException.class)
                    .hasMessageContaining("Request not found");
        }

        @Test @DisplayName("throws 400 when request not in PAYMENT_PENDING status")
        void wrongStatus() {
            paymentPendingRequest.setStatus(RequestStatus.DRAFT);
            given(requestRepository.findByIdAndUserId(100L, 1L))
                    .willReturn(Optional.of(paymentPendingRequest));
            assertThatThrownBy(() -> svc.createBookingOrder(1L, "100"))
                    .isInstanceOf(ApiException.class)
                    .hasMessageContaining("payment-pending");
        }

        @Test @DisplayName("throws 400 when duplicate active payment exists (CREATED blocked)")
        void duplicateActivePaymentBlocked() {
            given(requestRepository.findByIdAndUserId(100L, 1L))
                    .willReturn(Optional.of(paymentPendingRequest));
            given(paymentRepository.existsByRequestIdAndTypeAndStatusIn(
                    eq(100L), eq(PaymentType.BOOKING_FEE), anyList()))
                    .willReturn(true);
            assertThatThrownBy(() -> svc.createBookingOrder(1L, "100"))
                    .isInstanceOf(ApiException.class)
                    .hasMessageContaining("already exists");
        }
    }

    // ── verifyPayment ─────────────────────────────────────────────────────────

    @Nested @DisplayName("verifyPayment")
    class VerifyPayment {

        @Test @DisplayName("valid signature: marks SUCCESS and transitions request → GARAGE_SELECTED")
        void validSignatureDirectGarage() {
            given(paymentRepository.findByIdAndUserId(300L, 1L))
                    .willReturn(Optional.of(createdPayment));
            given(razorpayService.verifySignature("order_test123", "pay_xyz", "sig123"))
                    .willReturn(true);
            given(paymentRepository.save(any())).willAnswer(inv -> inv.getArgument(0));
            given(requestRepository.findById(100L))
                    .willReturn(Optional.of(paymentPendingRequest));
            given(requestRepository.save(any())).willAnswer(inv -> inv.getArgument(0));

            VerifyPaymentRequest req = new VerifyPaymentRequest(
                    "order_test123", "pay_xyz", "sig123", "300");
            PaymentDto dto = svc.verifyPayment(1L, req);

            assertThat(dto.getStatus()).isEqualTo(PaymentStatus.SUCCESS);
            assertThat(paymentPendingRequest.getStatus())
                    .isEqualTo(RequestStatus.GARAGE_SELECTED);
        }

        @Test @DisplayName("valid signature: broadcast request → BROADCASTED")
        void validSignatureBroadcast() {
            createdPayment.setRequest(broadcastRequest);
            createdPayment.setGarage(null);
            given(paymentRepository.findByIdAndUserId(300L, 1L))
                    .willReturn(Optional.of(createdPayment));
            given(razorpayService.verifySignature("order_test123", "pay_xyz", "sig123"))
                    .willReturn(true);
            given(paymentRepository.save(any())).willAnswer(inv -> inv.getArgument(0));
            given(requestRepository.findById(101L))
                    .willReturn(Optional.of(broadcastRequest));
            given(requestRepository.save(any())).willAnswer(inv -> inv.getArgument(0));

            svc.verifyPayment(1L, new VerifyPaymentRequest(
                    "order_test123", "pay_xyz", "sig123", "300"));

            assertThat(broadcastRequest.getStatus()).isEqualTo(RequestStatus.BROADCASTED);
        }

        @Test @DisplayName("invalid signature → 400 and payment marked FAILED")
        void invalidSignature() {
            given(paymentRepository.findByIdAndUserId(300L, 1L))
                    .willReturn(Optional.of(createdPayment));
            given(razorpayService.verifySignature(any(), any(), any())).willReturn(false);
            given(paymentRepository.save(any())).willAnswer(inv -> inv.getArgument(0));

            assertThatThrownBy(() -> svc.verifyPayment(1L,
                    new VerifyPaymentRequest("order_test123", "pay_xyz", "badsig", "300")))
                    .isInstanceOf(ApiException.class)
                    .hasMessageContaining("Invalid payment signature");
            assertThat(createdPayment.getStatus()).isEqualTo(PaymentStatus.FAILED);
        }

        @Test @DisplayName("wrong orderId in submission → 400 (cross-order spoofing guard)")
        void orderIdMismatch() {
            given(paymentRepository.findByIdAndUserId(300L, 1L))
                    .willReturn(Optional.of(createdPayment));

            assertThatThrownBy(() -> svc.verifyPayment(1L,
                    new VerifyPaymentRequest("order_WRONG", "pay_xyz", "sig", "300")))
                    .isInstanceOf(ApiException.class)
                    .hasMessageContaining("Invalid payment details");
        }

        @Test @DisplayName("duplicate verification → 400")
        void duplicateVerification() {
            createdPayment.setStatus(PaymentStatus.SUCCESS);
            given(paymentRepository.findByIdAndUserId(300L, 1L))
                    .willReturn(Optional.of(createdPayment));

            assertThatThrownBy(() -> svc.verifyPayment(1L,
                    new VerifyPaymentRequest("order_test123", "pay_xyz", "sig", "300")))
                    .isInstanceOf(ApiException.class)
                    .hasMessageContaining("already verified");
        }

        @Test @DisplayName("cross-user payment access → 404")
        void crossUserDenied() {
            given(paymentRepository.findByIdAndUserId(300L, 5L))
                    .willReturn(Optional.empty());

            assertThatThrownBy(() -> svc.verifyPayment(5L,
                    new VerifyPaymentRequest("order_test123", "pay_xyz", "sig", "300")))
                    .isInstanceOf(ApiException.class)
                    .hasMessageContaining("Payment not found");
        }
    }

    // ── handleWebhook ─────────────────────────────────────────────────────────

    @Nested @DisplayName("handleWebhook")
    class HandleWebhook {

        private final String capturedEvent = """
            {"event":"payment.captured","payload":{"payment":{"entity":
            {"id":"pay_live123","order_id":"order_test123"}}}}
            """;
        private final String failedEvent = """
            {"event":"payment.failed","payload":{"payment":{"entity":
            {"id":"pay_live456","order_id":"order_test123",
             "error_description":"Insufficient funds"}}}}
            """;

        @Test @DisplayName("valid signature: payment.captured → SUCCESS")
        void capturedEventSuccess() {
            given(razorpayService.verifyWebhookSignature(capturedEvent, "sig_valid"))
                    .willReturn(true);
            given(paymentRepository.findByRazorpayPaymentId("pay_live123"))
                    .willReturn(Optional.of(createdPayment));
            given(paymentRepository.save(any())).willAnswer(inv -> inv.getArgument(0));

            svc.handleWebhook(capturedEvent, "sig_valid");

            assertThat(createdPayment.getStatus()).isEqualTo(PaymentStatus.SUCCESS);
        }

        @Test @DisplayName("invalid signature → 400")
        void invalidSignature() {
            given(razorpayService.verifyWebhookSignature(any(), eq("bad_sig")))
                    .willReturn(false);

            assertThatThrownBy(() -> svc.handleWebhook(capturedEvent, "bad_sig"))
                    .isInstanceOf(ApiException.class)
                    .hasMessageContaining("Invalid webhook signature");
        }

        @Test @DisplayName("duplicate captured event: already-SUCCESS skipped")
        void duplicateCapturedIdempotent() {
            createdPayment.setStatus(PaymentStatus.SUCCESS);
            given(razorpayService.verifyWebhookSignature(capturedEvent, "sig_valid"))
                    .willReturn(true);
            given(paymentRepository.findByRazorpayPaymentId("pay_live123"))
                    .willReturn(Optional.of(createdPayment));

            svc.handleWebhook(capturedEvent, "sig_valid");

            // save must NOT be called for already-SUCCESS
            verify(paymentRepository, never()).save(any());
        }

        @Test @DisplayName("payment.failed → FAILED with reason")
        void failedEvent() {
            given(razorpayService.verifyWebhookSignature(failedEvent, "sig_valid"))
                    .willReturn(true);
            lenient().when(paymentRepository.findByRazorpayPaymentId(any())).thenReturn(Optional.empty());
            given(paymentRepository.findByRazorpayOrderId("order_test123"))
                    .willReturn(Optional.of(createdPayment));
            given(paymentRepository.save(any())).willAnswer(inv -> inv.getArgument(0));

            svc.handleWebhook(failedEvent, "sig_valid");

            assertThat(createdPayment.getStatus()).isEqualTo(PaymentStatus.FAILED);
            assertThat(createdPayment.getFailureReason()).contains("Insufficient funds");
        }

        @Test @DisplayName("late failed event CANNOT downgrade a SUCCESS payment")
        void failedAfterSuccessIgnored() {
            createdPayment.setStatus(PaymentStatus.SUCCESS);
            given(razorpayService.verifyWebhookSignature(failedEvent, "sig_valid"))
                    .willReturn(true);
            lenient().when(paymentRepository.findByRazorpayPaymentId(any())).thenReturn(Optional.empty());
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
            lenient().when(paymentRepository.findByRazorpayPaymentId(any())).thenReturn(Optional.empty());
            given(paymentRepository.findByRazorpayOrderId(any()))
                    .willReturn(Optional.empty());

            // Should not throw
            svc.handleWebhook(failedEvent, "sig_valid");
            verify(paymentRepository, never()).save(any());
        }
    }

    // ── demo payments ─────────────────────────────────────────────────────────

    @Nested @DisplayName("Demo payments")
    class DemoPayments {

        @BeforeEach
        void enableDemo() {
            ReflectionTestUtils.setField(svc, "demoMode", true);
        }

        @Test @DisplayName("demo mode disabled → 403")
        void demoDisabled() {
            ReflectionTestUtils.setField(svc, "demoMode", false);
            assertThatThrownBy(() -> svc.createDemoBookingOrder(1L, "100"))
                    .isInstanceOf(ApiException.class)
                    .hasMessageContaining("demo mode");
        }

        @Test @DisplayName("createDemoBookingOrder: success, DRAFT → PAYMENT_PENDING → creates payment")
        void createDemoOrderFromDraft() {
            paymentPendingRequest.setStatus(RequestStatus.DRAFT);
            given(requestRepository.findByIdAndUserId(100L, 1L))
                    .willReturn(Optional.of(paymentPendingRequest));
            given(paymentRepository.existsByRequestIdAndTypeAndStatusIn(
                    any(), any(), anyList())).willReturn(false);
            lenient().when(userRepository.findById(1L)).thenReturn(Optional.of(user));
            given(requestRepository.save(any())).willAnswer(inv -> inv.getArgument(0));
            given(paymentRepository.save(any())).willAnswer(inv -> {
                Payment p = inv.getArgument(0); p.setId(400L); return p; });

            CreateOrderResponse resp = svc.createDemoBookingOrder(1L, "100");

            assertThat(resp.getIsDemoMode()).isTrue();
            assertThat(resp.getPaymentId()).isEqualTo("400");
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

        @Test @DisplayName("confirmDemoPayment: duplicate confirmation → 400")
        void confirmDemoDuplicate() {
            Payment demoPaid = new Payment();
            demoPaid.setId(400L);
            demoPaid.setUser(user);
            demoPaid.setType(PaymentType.DEMO_BOOKING_FEE);
            demoPaid.setStatus(PaymentStatus.DEMO_PAID);
            given(paymentRepository.findByIdAndUserId(400L, 1L))
                    .willReturn(Optional.of(demoPaid));

            assertThatThrownBy(() -> svc.confirmDemoPayment(1L, "400"))
                    .isInstanceOf(ApiException.class)
                    .hasMessageContaining("already confirmed");
        }
    }

    // ── getMyPayments ─────────────────────────────────────────────────────────

    @Test @DisplayName("getMyPayments returns only caller's payments")
    void getMyPayments() {
        given(paymentRepository.findByUserIdOrderByCreatedAtDesc(1L))
                .willReturn(List.of(createdPayment));

        List<PaymentDto> dtos = svc.getMyPayments(1L);
        assertThat(dtos).hasSize(1);
        assertThat(dtos.get(0).get_id()).isEqualTo("300");
    }

    // ── getGaragePayments ─────────────────────────────────────────────────────

    @Test @DisplayName("getGaragePayments: sums earnings for SUCCESS+DEMO_PAID")
    void getGaragePayments() {
        Payment p1 = new Payment();
        p1.setId(301L); p1.setAmount(new BigDecimal("99.00"));
        p1.setStatus(PaymentStatus.SUCCESS); p1.setType(PaymentType.BOOKING_FEE);
        p1.setUser(user); p1.setRequest(paymentPendingRequest);
        Payment p2 = new Payment();
        p2.setId(302L); p2.setAmount(new BigDecimal("99.00"));
        p2.setStatus(PaymentStatus.DEMO_PAID); p2.setType(PaymentType.DEMO_BOOKING_FEE);
        p2.setUser(user); p2.setRequest(paymentPendingRequest);

        given(garageRepository.findByOwnerId(2L)).willReturn(Optional.of(garage));
        given(paymentRepository.findByGarageIdAndStatusInOrderByCreatedAtDesc(
                eq(20L), anyList())).willReturn(List.of(p1, p2));

        GaragePaymentSummaryDto summary = svc.getGaragePayments(2L);

        assertThat(summary.getPayments()).hasSize(2);
        assertThat(summary.getTotalEarnings()).isEqualByComparingTo("198.00");
    }

    // ── getPayment ownership ──────────────────────────────────────────────────

    @Test @DisplayName("getPayment: payment owner can access")
    void getPaymentOwner() {
        given(paymentRepository.findById(300L)).willReturn(Optional.of(createdPayment));
        PaymentDto dto = svc.getPayment(300L, 1L, "USER");
        assertThat(dto.get_id()).isEqualTo("300");
    }

    @Test @DisplayName("getPayment: unrelated user → 403")
    void getPaymentUnrelated() {
        given(paymentRepository.findById(300L)).willReturn(Optional.of(createdPayment));
        given(garageRepository.findByOwnerId(5L)).willReturn(Optional.empty());

        assertThatThrownBy(() -> svc.getPayment(300L, 5L, "USER"))
                .isInstanceOf(ApiException.class)
                .hasMessageContaining("Access denied");
    }
}
