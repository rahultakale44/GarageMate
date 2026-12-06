package com.garagemate.api.domain.payment;

import com.garagemate.api.domain.garage.Garage;
import com.garagemate.api.domain.garage.GarageRepository;
import com.garagemate.api.domain.notification.NotificationService;
import com.garagemate.api.domain.quotation.Quotation;
import com.garagemate.api.domain.quotation.QuotationRepository;
import com.garagemate.api.domain.quotation.QuotationStatus;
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
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.*;

/**
 * Tests for PaymentService.createFinalOrder() and final-payment fulfilment
 * via verifyPayment() with FINAL_SERVICE_PAYMENT type.
 */
@ExtendWith(MockitoExtension.class)
@DisplayName("PaymentService — Final Service Payment")
class PaymentServiceQuotationTest {

    @Mock private PaymentRepository           paymentRepository;
    @Mock private AssistanceRequestRepository requestRepository;
    @Mock private GarageRepository            garageRepository;
    @Mock private UserRepository              userRepository;
    @Mock private RazorpayService             razorpayService;
    @Mock private NotificationService         notificationService;
    @Mock private com.garagemate.api.websocket.RealTimeEventService realTimeEventService;
    @Mock private QuotationRepository         quotationRepository;

    @InjectMocks private PaymentService svc;

    private User user;
    private User garageOwner;
    private Garage garage;
    private AssistanceRequest approvedRequest;
    private AssistanceRequest finalPendingRequest;
    private Quotation approvedQuotation;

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

        approvedRequest = new AssistanceRequest();
        approvedRequest.setId(100L);
        approvedRequest.setUser(user);
        approvedRequest.setGarage(garage);
        approvedRequest.setIssueCategory(IssueCategory.ENGINE_OVERHEATING);
        approvedRequest.setIssueDescription("Engine trouble");
        approvedRequest.setLatitude(new BigDecimal("12.9716"));
        approvedRequest.setLongitude(new BigDecimal("77.5946"));
        approvedRequest.setAddress("Test Location");
        approvedRequest.setStatus(RequestStatus.QUOTATION_APPROVED);
        approvedRequest.setUrgency(Urgency.MEDIUM);
        approvedRequest.setBookingFee(new BigDecimal("99.00"));
        approvedRequest.setIssueImages(new ArrayList<>());
        approvedRequest.setStatusHistory(new ArrayList<>());

        finalPendingRequest = new AssistanceRequest();
        finalPendingRequest.setId(101L);
        finalPendingRequest.setUser(user);
        finalPendingRequest.setGarage(garage);
        finalPendingRequest.setIssueCategory(IssueCategory.ENGINE_OVERHEATING);
        finalPendingRequest.setIssueDescription("Engine trouble");
        finalPendingRequest.setLatitude(new BigDecimal("12.9716"));
        finalPendingRequest.setLongitude(new BigDecimal("77.5946"));
        finalPendingRequest.setAddress("Test Location");
        finalPendingRequest.setStatus(RequestStatus.FINAL_PAYMENT_PENDING);
        finalPendingRequest.setUrgency(Urgency.MEDIUM);
        finalPendingRequest.setBookingFee(new BigDecimal("99.00"));
        finalPendingRequest.setIssueImages(new ArrayList<>());
        finalPendingRequest.setStatusHistory(new ArrayList<>());

        approvedQuotation = Quotation.builder()
                .id(500L)
                .request(approvedRequest)
                .garage(garage)
                .user(user)
                .inspectionNotes("Engine needs new valves — full inspection done")
                .labourCharge(new BigDecimal("1500.00"))
                .visitingCharge(new BigDecimal("99.00"))
                .tax(new BigDecimal("100.00"))
                .discount(BigDecimal.ZERO)
                .totalAmount(new BigDecimal("2099.00"))
                .estimatedRepairTime("4 hours")
                .validUntil(LocalDateTime.now().plusHours(24))
                .status(QuotationStatus.APPROVED)
                .build();
        approvedQuotation.setParts(new ArrayList<>());
    }

    // ── createFinalOrder ──────────────────────────────────────────────────────

    @Nested @DisplayName("createFinalOrder")
    class CreateFinalOrder {

        @Test @DisplayName("creates Razorpay order using approved quotation totalAmount")
        void createsFinalOrderFromQuotation() throws Exception {
            given(requestRepository.findByIdAndUserId(100L, 1L))
                    .willReturn(Optional.of(approvedRequest));
            given(paymentRepository.findActiveByRequestIdAndType(
                    100L, PaymentType.FINAL_SERVICE_PAYMENT))
                    .willReturn(Optional.empty());
            given(quotationRepository.findFirstByRequestIdAndStatusOrderByCreatedAtDesc(
                    100L, QuotationStatus.APPROVED))
                    .willReturn(Optional.of(approvedQuotation));

            Order mockOrder = new Order(new JSONObject()
                    .put("id", "order_final_xyz")
                    .put("amount", 209900)   // 2099.00 × 100
                    .put("currency", "INR"));
            given(razorpayService.createOrder(eq(209900), any())).willReturn(mockOrder);
            given(userRepository.findById(1L)).willReturn(Optional.of(user));
            given(paymentRepository.save(any())).willAnswer(inv -> {
                Payment p = inv.getArgument(0);
                p.setId(400L);
                return p;
            });
            given(requestRepository.save(any())).willReturn(approvedRequest);

            var resp = svc.createFinalOrder(1L, "100");

            assertThat(resp.getOrderId()).isEqualTo("order_final_xyz");
            assertThat(resp.getAmount()).isEqualTo(209900L);
            assertThat(resp.getPaymentId()).isEqualTo("400");
            // Quotation total used — NOT any frontend amount
            verify(razorpayService).createOrder(eq(209900), any());
        }

        @Test @DisplayName("FINAL_PAYMENT_PENDING status also allowed")
        void finalPaymentPendingStatusAllowed() throws Exception {
            given(requestRepository.findByIdAndUserId(101L, 1L))
                    .willReturn(Optional.of(finalPendingRequest));
            given(paymentRepository.findActiveByRequestIdAndType(
                    101L, PaymentType.FINAL_SERVICE_PAYMENT))
                    .willReturn(Optional.empty());
            given(quotationRepository.findFirstByRequestIdAndStatusOrderByCreatedAtDesc(
                    101L, QuotationStatus.APPROVED))
                    .willReturn(Optional.of(approvedQuotation));

            Order mockOrder = new Order(new JSONObject()
                    .put("id", "order_final_abc")
                    .put("amount", 209900)
                    .put("currency", "INR"));
            given(razorpayService.createOrder(eq(209900), any())).willReturn(mockOrder);
            given(userRepository.findById(1L)).willReturn(Optional.of(user));
            given(paymentRepository.save(any())).willAnswer(inv -> {
                Payment p = inv.getArgument(0);
                p.setId(401L);
                return p;
            });

            var resp = svc.createFinalOrder(1L, "101");
            assertThat(resp.getOrderId()).isEqualTo("order_final_abc");
            // FINAL_PAYMENT_PENDING — no extra request.save() for status transition
            verify(requestRepository, never()).save(any());
        }

        @Test @DisplayName("reuses existing CREATED final payment on retry")
        void reusesExistingCreatedPayment() {
            Payment existingFinal = new Payment();
            existingFinal.setId(400L);
            existingFinal.setUser(user);
            existingFinal.setRequest(approvedRequest);
            existingFinal.setType(PaymentType.FINAL_SERVICE_PAYMENT);
            existingFinal.setAmount(new BigDecimal("2099.00"));
            existingFinal.setRazorpayOrderId("order_final_existing");
            existingFinal.setStatus(PaymentStatus.CREATED);

            given(requestRepository.findByIdAndUserId(100L, 1L))
                    .willReturn(Optional.of(approvedRequest));
            given(paymentRepository.findActiveByRequestIdAndType(
                    100L, PaymentType.FINAL_SERVICE_PAYMENT))
                    .willReturn(Optional.of(existingFinal));

            var resp = svc.createFinalOrder(1L, "100");

            assertThat(resp.getOrderId()).isEqualTo("order_final_existing");
            assertThat(resp.getPaymentId()).isEqualTo("400");
            verify(razorpayService, never()).createOrder(anyInt(), any());
        }

        @Test @DisplayName("rejects when no approved quotation exists")
        void rejectsNoApprovedQuotation() {
            given(requestRepository.findByIdAndUserId(100L, 1L))
                    .willReturn(Optional.of(approvedRequest));
            given(paymentRepository.findActiveByRequestIdAndType(
                    100L, PaymentType.FINAL_SERVICE_PAYMENT))
                    .willReturn(Optional.empty());
            given(quotationRepository.findFirstByRequestIdAndStatusOrderByCreatedAtDesc(
                    100L, QuotationStatus.APPROVED))
                    .willReturn(Optional.empty());

            assertThatThrownBy(() -> svc.createFinalOrder(1L, "100"))
                    .isInstanceOf(ApiException.class)
                    .hasMessageContaining("No approved quotation");
        }

        @Test @DisplayName("rejects when already SUCCESS")
        void rejectsAlreadyPaid() {
            Payment successPay = new Payment();
            successPay.setId(400L);
            successPay.setStatus(PaymentStatus.SUCCESS);
            successPay.setType(PaymentType.FINAL_SERVICE_PAYMENT);

            given(requestRepository.findByIdAndUserId(100L, 1L))
                    .willReturn(Optional.of(approvedRequest));
            given(paymentRepository.findActiveByRequestIdAndType(
                    100L, PaymentType.FINAL_SERVICE_PAYMENT))
                    .willReturn(Optional.of(successPay));

            assertThatThrownBy(() -> svc.createFinalOrder(1L, "100"))
                    .isInstanceOf(ApiException.class)
                    .hasMessageContaining("already completed");
        }

        @Test @DisplayName("rejects wrong request status (e.g. PAID)")
        void rejectsWrongStatus() {
            approvedRequest.setStatus(RequestStatus.PAID);
            given(requestRepository.findByIdAndUserId(100L, 1L))
                    .willReturn(Optional.of(approvedRequest));

            assertThatThrownBy(() -> svc.createFinalOrder(1L, "100"))
                    .isInstanceOf(ApiException.class)
                    .hasMessageContaining("approved quotation");
        }

        @Test @DisplayName("advances request to FINAL_PAYMENT_PENDING when status is QUOTATION_APPROVED")
        void advancesStatusToFinalPaymentPending() throws Exception {
            given(requestRepository.findByIdAndUserId(100L, 1L))
                    .willReturn(Optional.of(approvedRequest));
            given(paymentRepository.findActiveByRequestIdAndType(
                    100L, PaymentType.FINAL_SERVICE_PAYMENT))
                    .willReturn(Optional.empty());
            given(quotationRepository.findFirstByRequestIdAndStatusOrderByCreatedAtDesc(
                    100L, QuotationStatus.APPROVED))
                    .willReturn(Optional.of(approvedQuotation));

            Order mockOrder = new Order(new JSONObject()
                    .put("id", "order_final_xyz")
                    .put("amount", 209900)
                    .put("currency", "INR"));
            given(razorpayService.createOrder(anyInt(), any())).willReturn(mockOrder);
            given(userRepository.findById(1L)).willReturn(Optional.of(user));
            given(paymentRepository.save(any())).willAnswer(inv -> {
                Payment p = inv.getArgument(0);
                p.setId(400L);
                return p;
            });
            given(requestRepository.save(any())).willReturn(approvedRequest);

            svc.createFinalOrder(1L, "100");

            // QUOTATION_APPROVED → should trigger save to advance to FINAL_PAYMENT_PENDING
            verify(requestRepository).save(argThat(r ->
                    r.getStatus() == RequestStatus.FINAL_PAYMENT_PENDING));
        }
    }

    // ── fulfillFinalPayment (via verifyPayment with FINAL_SERVICE_PAYMENT) ────

    @Nested @DisplayName("fulfillFinalPayment")
    class FulfillFinalPayment {

        private Payment finalPayment;
        private com.garagemate.api.domain.payment.dto.VerifyPaymentRequest verifyReq;

        @BeforeEach
        void setUpFinalPayment() {
            finalPayment = new Payment();
            finalPayment.setId(400L);
            finalPayment.setUser(user);
            finalPayment.setRequest(finalPendingRequest);
            finalPayment.setGarage(garage);
            finalPayment.setType(PaymentType.FINAL_SERVICE_PAYMENT);
            finalPayment.setAmount(new BigDecimal("2099.00"));
            finalPayment.setRazorpayOrderId("order_final_xyz");
            finalPayment.setStatus(PaymentStatus.CREATED);

            verifyReq = new com.garagemate.api.domain.payment.dto.VerifyPaymentRequest(
                    "order_final_xyz", "pay_final_abc", "sig_final_xyz", "400");
        }

        @Test @DisplayName("verifyPayment with FINAL_SERVICE_PAYMENT → request transitions to PAID")
        void finalPaymentVerifyTransitionsRequestToPaid() {
            given(paymentRepository.findByIdAndUserId(400L, 1L))
                    .willReturn(Optional.of(finalPayment));
            given(razorpayService.verifySignature(
                    "order_final_xyz", "pay_final_abc", "sig_final_xyz"))
                    .willReturn(true);

            com.razorpay.Payment rzpPayment = mockRzpPayment(
                    "captured", "order_final_xyz", 209900);
            given(razorpayService.fetchPayment("pay_final_abc")).willReturn(rzpPayment);
            given(paymentRepository.save(any())).willReturn(finalPayment);
            given(requestRepository.findById(101L))
                    .willReturn(Optional.of(finalPendingRequest));
            given(requestRepository.save(any())).willReturn(finalPendingRequest);

            var result = svc.verifyPayment(1L, verifyReq);

            assertThat(result.getStatus()).isEqualTo(PaymentStatus.SUCCESS);

            // Request must have advanced to PAID
            verify(requestRepository).save(argThat(r ->
                    r.getStatus() == RequestStatus.PAID));

            // Both user and garage owner notified
            verify(notificationService, times(2))
                    .createNotification(any(), any(), eq("PAYMENT_SUCCESSFUL"),
                            any(), any(), any());
        }

        @Test @DisplayName("fulfillFinalPayment is idempotent — skips if already PAID")
        void idempotentIfAlreadyPaid() {
            finalPendingRequest.setStatus(RequestStatus.PAID);
            given(paymentRepository.findByIdAndUserId(400L, 1L))
                    .willReturn(Optional.of(finalPayment));
            given(razorpayService.verifySignature(
                    "order_final_xyz", "pay_final_abc", "sig_final_xyz"))
                    .willReturn(true);

            com.razorpay.Payment rzpPayment = mockRzpPayment(
                    "captured", "order_final_xyz", 209900);
            given(razorpayService.fetchPayment("pay_final_abc")).willReturn(rzpPayment);
            given(paymentRepository.save(any())).willReturn(finalPayment);
            given(requestRepository.findById(101L))
                    .willReturn(Optional.of(finalPendingRequest));

            svc.verifyPayment(1L, verifyReq);

            // Request already PAID — save should NOT be called for it
            verify(requestRepository, never()).save(any());
            // No notification on idempotent skip
            verify(notificationService, never()).createNotification(any(), any(), any(),
                    any(), any(), any());
        }

        @Test @DisplayName("webhook captured for FINAL_SERVICE_PAYMENT → request transitions to PAID")
        void webhookFinalPaymentFulfils() {
            finalPayment.setStatus(PaymentStatus.CREATED);
            given(paymentRepository.findByRazorpayPaymentId("pay_final_abc"))
                    .willReturn(Optional.of(finalPayment));
            given(paymentRepository.save(any())).willReturn(finalPayment);
            given(requestRepository.findById(101L))
                    .willReturn(Optional.of(finalPendingRequest));
            given(requestRepository.save(any())).willReturn(finalPendingRequest);

            svc.handleWebhookCaptured("pay_final_abc", "order_final_xyz",
                    209900, "INR");  // 2099.00 × 100 paise, INR

            verify(requestRepository).save(argThat(r ->
                    r.getStatus() == RequestStatus.PAID));
        }
    }

    // ── Helper ────────────────────────────────────────────────────────────────

    private com.razorpay.Payment mockRzpPayment(String status, String orderId, int amountPaise) {
        try {
            JSONObject json = new JSONObject()
                    .put("id", "pay_final_abc")
                    .put("status", status)
                    .put("order_id", orderId)
                    .put("amount", amountPaise)
                    .put("currency", "INR");
            return new com.razorpay.Payment(json);
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }
}
