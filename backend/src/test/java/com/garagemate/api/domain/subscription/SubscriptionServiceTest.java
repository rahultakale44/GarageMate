package com.garagemate.api.domain.subscription;

import com.garagemate.api.domain.garage.Garage;
import com.garagemate.api.domain.garage.GarageRepository;
import com.garagemate.api.domain.garage.VerificationStatus;
import com.garagemate.api.domain.payment.*;
import com.garagemate.api.domain.subscription.dto.*;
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
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
@DisplayName("SubscriptionService")
class SubscriptionServiceTest {

    @Mock private SubscriptionRepository subscriptionRepository;
    @Mock private PaymentRepository      paymentRepository;
    @Mock private UserRepository         userRepository;
    @Mock private GarageRepository       garageRepository;
    @Mock private RazorpayService        razorpayService;

    @InjectMocks private SubscriptionService svc;

    private User user;
    private User garageOwner;
    private Garage garage;
    private Subscription activeSubscription;
    private Subscription pendingSubscription;

    @BeforeEach
    void setUp() {
        user = User.builder().id(1L).name("Alice")
                .email("alice@test.com").role(UserRole.USER).build();
        garageOwner = User.builder().id(2L).name("Owner")
                .email("owner@test.com").role(UserRole.GARAGE_OWNER).build();

        garage = new Garage();
        garage.setId(20L);
        garage.setOwner(garageOwner);
        garage.setName("Quick Fix Garage");
        garage.setPhone("9876543210");
        garage.setAddress("123 Main St");
        garage.setCity("Mumbai");
        garage.setState("Maharashtra");
        garage.setPincode("400001");
        garage.setLatitude(new BigDecimal("12.9716"));
        garage.setLongitude(new BigDecimal("77.5946"));
        garage.setServiceRadius(10);
        garage.setVerificationStatus(VerificationStatus.APPROVED);
        garage.setAvailable(true);
        garage.setRating(BigDecimal.ZERO);
        garage.setReviewCount(0);
        garage.setVisitingCharge(new BigDecimal("99.00"));
        garage.setServices(new ArrayList<>());
        garage.setSupportedVehicleTypes(new ArrayList<>());
        garage.setImages(new ArrayList<>());
        garage.setServicePricing(new ArrayList<>());
        garage.setVerificationHistory(new ArrayList<>());

        activeSubscription = Subscription.builder()
                .id(100L)
                .user(user)
                .userRole(UserRole.USER)
                .plan(SubscriptionPlan.DRIVER_PRO)
                .status(SubscriptionStatus.ACTIVE)
                .billingCycle(BillingCycle.MONTHLY)
                .amount(new BigDecimal("199.00"))
                .startsAt(LocalDateTime.now().minusDays(5))
                .expiresAt(LocalDateTime.now().plusDays(25))
                .razorpayOrderId("order_active_xyz")
                .razorpayPaymentId("pay_active_abc")
                .build();

        pendingSubscription = Subscription.builder()
                .id(101L)
                .user(user)
                .userRole(UserRole.USER)
                .plan(SubscriptionPlan.DRIVER_PRO)
                .status(SubscriptionStatus.PENDING)
                .billingCycle(BillingCycle.MONTHLY)
                .amount(new BigDecimal("199.00"))
                .startsAt(LocalDateTime.now())
                .expiresAt(LocalDateTime.now().plusMonths(1))
                .razorpayOrderId("order_pending_xyz")
                .build();
    }

    // ── getAvailablePlans ─────────────────────────────────────────────────────

    @Nested @DisplayName("getAvailablePlans")
    class GetAvailablePlans {

        @Test @DisplayName("USER sees only DRIVER_PRO")
        void userSeesDriverProOnly() {
            List<PlanDto> plans = svc.getAvailablePlans(UserRole.USER);
            assertThat(plans).hasSize(1);
            assertThat(plans.get(0).id()).isEqualTo("DRIVER_PRO");
            assertThat(plans.get(0).pricing().monthly()).isEqualTo(199);
            assertThat(plans.get(0).pricing().annual()).isEqualTo(1999);
        }

        @Test @DisplayName("GARAGE_OWNER sees PARTNER_PRO and PARTNER_BUSINESS")
        void garageOwnerSeesTwoPaidPlans() {
            List<PlanDto> plans = svc.getAvailablePlans(UserRole.GARAGE_OWNER);
            assertThat(plans).hasSize(2);
            assertThat(plans).extracting(PlanDto::id)
                    .containsExactlyInAnyOrder("PARTNER_PRO", "PARTNER_BUSINESS");
        }

        @Test @DisplayName("PARTNER_PRO pricing is correct (499 monthly, 4999 annual)")
        void partnerProPricing() {
            List<PlanDto> plans = svc.getAvailablePlans(UserRole.GARAGE_OWNER);
            PlanDto pro = plans.stream()
                    .filter(p -> p.id().equals("PARTNER_PRO")).findFirst().orElseThrow();
            assertThat(pro.pricing().monthly()).isEqualTo(499);
            assertThat(pro.pricing().annual()).isEqualTo(4999);
        }

        @Test @DisplayName("PARTNER_BUSINESS pricing is correct (1499 monthly, 14999 annual)")
        void partnerBusinessPricing() {
            List<PlanDto> plans = svc.getAvailablePlans(UserRole.GARAGE_OWNER);
            PlanDto biz = plans.stream()
                    .filter(p -> p.id().equals("PARTNER_BUSINESS")).findFirst().orElseThrow();
            assertThat(biz.pricing().monthly()).isEqualTo(1499);
            assertThat(biz.pricing().annual()).isEqualTo(14999);
        }
    }

    // ── getMySubscription ─────────────────────────────────────────────────────

    @Nested @DisplayName("getMySubscription")
    class GetMySubscription {

        @Test @DisplayName("active USER subscription returns isFree=false")
        void returnsActiveSubscription() {
            given(subscriptionRepository.findActiveOrPendingByUserId(1L))
                    .willReturn(List.of(activeSubscription));

            MySubscriptionResponse resp = svc.getMySubscription(1L, UserRole.USER);

            assertThat(resp.getIsFree()).isFalse();
            assertThat(resp.getPlan()).isEqualTo(SubscriptionPlan.DRIVER_PRO);
            assertThat(resp.getStatus()).isEqualTo(SubscriptionStatus.ACTIVE);
            assertThat(resp.getSubscription()).isNotNull();
        }

        @Test @DisplayName("free USER (no subscription) returns isFree=true with DRIVER_FREE plan")
        void freeUserReturnsDriverFree() {
            given(subscriptionRepository.findActiveOrPendingByUserId(1L))
                    .willReturn(List.of());

            MySubscriptionResponse resp = svc.getMySubscription(1L, UserRole.USER);

            assertThat(resp.getIsFree()).isTrue();
            assertThat(resp.getPlan()).isEqualTo(SubscriptionPlan.DRIVER_FREE);
            assertThat(resp.getStatus()).isEqualTo(SubscriptionStatus.ACTIVE);
            assertThat(resp.getSubscription()).isNull();
        }

        @Test @DisplayName("free GARAGE_OWNER returns isFree=true with PARTNER_FREE plan")
        void freeGarageOwnerReturnsPartnerFree() {
            given(subscriptionRepository.findActiveOrPendingByUserId(2L))
                    .willReturn(List.of());

            MySubscriptionResponse resp = svc.getMySubscription(2L, UserRole.GARAGE_OWNER);

            assertThat(resp.getIsFree()).isTrue();
            assertThat(resp.getPlan()).isEqualTo(SubscriptionPlan.PARTNER_FREE);
        }
    }

    // ── createSubscriptionOrder ───────────────────────────────────────────────

    @Nested @DisplayName("createSubscriptionOrder")
    class CreateSubscriptionOrder {

        @Test @DisplayName("creates order with server-authoritative price (199 INR → 19900 paise)")
        void createsOrderWithCorrectPrice() throws Exception {
            given(subscriptionRepository.findActiveOrPendingByUserId(1L))
                    .willReturn(List.of());
            given(userRepository.findById(1L)).willReturn(Optional.of(user));

            Order mockOrder = new Order(new JSONObject()
                    .put("id", "order_xyz").put("amount", 19900).put("currency", "INR"));
            given(razorpayService.createOrder(eq(19900), any())).willReturn(mockOrder);
            given(subscriptionRepository.save(any())).willAnswer(inv -> {
                Subscription s = inv.getArgument(0);
                s = Subscription.builder().id(100L).user(user).userRole(UserRole.USER)
                        .plan(s.getPlan()).status(s.getStatus()).billingCycle(s.getBillingCycle())
                        .amount(s.getAmount()).startsAt(s.getStartsAt()).expiresAt(s.getExpiresAt())
                        .razorpayOrderId(s.getRazorpayOrderId()).build();
                return s;
            });
            given(paymentRepository.save(any())).willAnswer(inv -> inv.getArgument(0));

            CreateOrderRequest req = new CreateOrderRequest(
                    SubscriptionPlan.DRIVER_PRO, BillingCycle.MONTHLY, null);
            CreateSubscriptionOrderResponse resp = svc.createSubscriptionOrder(1L, UserRole.USER, req);

            assertThat(resp.getOrderId()).isEqualTo("order_xyz");
            assertThat(resp.getAmount()).isEqualTo(19900L);
            assertThat(resp.getSubscriptionId()).isEqualTo("100");
            // Confirm Razorpay was called with 19900 paise, NOT any frontend amount
            verify(razorpayService).createOrder(eq(19900), any());
        }

        @Test @DisplayName("annual DRIVER_PRO uses 1999 INR (199900 paise)")
        void annualPriceCorrect() throws Exception {
            given(subscriptionRepository.findActiveOrPendingByUserId(1L))
                    .willReturn(List.of());
            given(userRepository.findById(1L)).willReturn(Optional.of(user));

            Order mockOrder = new Order(new JSONObject()
                    .put("id", "order_annual").put("amount", 199900).put("currency", "INR"));
            given(razorpayService.createOrder(eq(199900), any())).willReturn(mockOrder);
            given(subscriptionRepository.save(any())).willAnswer(inv -> {
                Subscription s = inv.getArgument(0);
                s = Subscription.builder().id(102L).user(user).userRole(UserRole.USER)
                        .plan(s.getPlan()).status(s.getStatus()).billingCycle(s.getBillingCycle())
                        .amount(s.getAmount()).startsAt(s.getStartsAt()).expiresAt(s.getExpiresAt())
                        .razorpayOrderId(s.getRazorpayOrderId()).build();
                return s;
            });
            given(paymentRepository.save(any())).willAnswer(inv -> inv.getArgument(0));

            CreateOrderRequest req = new CreateOrderRequest(
                    SubscriptionPlan.DRIVER_PRO, BillingCycle.ANNUAL, null);
            svc.createSubscriptionOrder(1L, UserRole.USER, req);

            verify(razorpayService).createOrder(eq(199900), any());
        }

        @Test @DisplayName("GARAGE_OWNER can purchase PARTNER_PRO with valid garageId")
        void garageOwnerPurchasesPartnerPro() throws Exception {
            given(subscriptionRepository.findActiveOrPendingByUserId(2L))
                    .willReturn(List.of());
            given(garageRepository.findById(20L)).willReturn(Optional.of(garage));
            given(userRepository.findById(2L)).willReturn(Optional.of(garageOwner));

            Order mockOrder = new Order(new JSONObject()
                    .put("id", "order_partner").put("amount", 49900).put("currency", "INR"));
            given(razorpayService.createOrder(eq(49900), any())).willReturn(mockOrder);
            given(subscriptionRepository.save(any())).willAnswer(inv -> {
                Subscription s = inv.getArgument(0);
                s = Subscription.builder().id(103L).user(garageOwner).userRole(UserRole.GARAGE_OWNER)
                        .plan(s.getPlan()).status(s.getStatus()).billingCycle(s.getBillingCycle())
                        .amount(s.getAmount()).startsAt(s.getStartsAt()).expiresAt(s.getExpiresAt())
                        .razorpayOrderId(s.getRazorpayOrderId()).build();
                return s;
            });
            given(paymentRepository.save(any())).willAnswer(inv -> inv.getArgument(0));

            CreateOrderRequest req = new CreateOrderRequest(
                    SubscriptionPlan.PARTNER_PRO, BillingCycle.MONTHLY, "20");
            CreateSubscriptionOrderResponse resp =
                    svc.createSubscriptionOrder(2L, UserRole.GARAGE_OWNER, req);

            assertThat(resp.getAmount()).isEqualTo(49900L);
            verify(razorpayService).createOrder(eq(49900), any());
        }

        @Test @DisplayName("rejects when USER tries to purchase PARTNER_PRO (wrong role)")
        void rejectsWrongRoleForPlan() {
            CreateOrderRequest req = new CreateOrderRequest(
                    SubscriptionPlan.PARTNER_PRO, BillingCycle.MONTHLY, null);

            assertThatThrownBy(() -> svc.createSubscriptionOrder(1L, UserRole.USER, req))
                    .isInstanceOf(ApiException.class)
                    .hasMessageContaining("not authorized");
        }

        @Test @DisplayName("rejects when GARAGE_OWNER tries to buy DRIVER_PRO")
        void rejectsDriverProForGarageOwner() {
            CreateOrderRequest req = new CreateOrderRequest(
                    SubscriptionPlan.DRIVER_PRO, BillingCycle.MONTHLY, "20");

            assertThatThrownBy(() -> svc.createSubscriptionOrder(2L, UserRole.GARAGE_OWNER, req))
                    .isInstanceOf(ApiException.class)
                    .hasMessageContaining("not authorized");
        }

        @Test @DisplayName("rejects when already has ACTIVE subscription")
        void rejectsWhenAlreadyActive() {
            given(subscriptionRepository.findActiveOrPendingByUserId(1L))
                    .willReturn(List.of(activeSubscription));

            CreateOrderRequest req = new CreateOrderRequest(
                    SubscriptionPlan.DRIVER_PRO, BillingCycle.MONTHLY, null);

            assertThatThrownBy(() -> svc.createSubscriptionOrder(1L, UserRole.USER, req))
                    .isInstanceOf(ApiException.class)
                    .hasMessageContaining("already have an active subscription");
        }

        @Test @DisplayName("GARAGE_OWNER without garageId gets 400")
        void rejectsGarageOwnerWithoutGarageId() {
            given(subscriptionRepository.findActiveOrPendingByUserId(2L))
                    .willReturn(List.of());

            CreateOrderRequest req = new CreateOrderRequest(
                    SubscriptionPlan.PARTNER_PRO, BillingCycle.MONTHLY, null);

            assertThatThrownBy(() -> svc.createSubscriptionOrder(2L, UserRole.GARAGE_OWNER, req))
                    .isInstanceOf(ApiException.class)
                    .hasMessageContaining("Garage ID is required");
        }

        @Test @DisplayName("PENDING subscription with same plan/interval is reused (checkout retry)")
        void reusesPendingSubscriptionOnRetry() {
            given(subscriptionRepository.findActiveOrPendingByUserId(1L))
                    .willReturn(List.of(pendingSubscription));
            given(paymentRepository.findByRazorpayOrderId("order_pending_xyz"))
                    .willReturn(Optional.empty());

            CreateOrderRequest req = new CreateOrderRequest(
                    SubscriptionPlan.DRIVER_PRO, BillingCycle.MONTHLY, null);
            CreateSubscriptionOrderResponse resp =
                    svc.createSubscriptionOrder(1L, UserRole.USER, req);

            assertThat(resp.getOrderId()).isEqualTo("order_pending_xyz");
            assertThat(resp.getSubscriptionId()).isEqualTo("101");
            verify(razorpayService, never()).createOrder(anyInt(), any());
        }

        @Test @DisplayName("PARTNER_BUSINESS uses 1499 INR (149900 paise)")
        void partnerBusinessMonthlyPrice() throws Exception {
            given(subscriptionRepository.findActiveOrPendingByUserId(2L))
                    .willReturn(List.of());
            given(garageRepository.findById(20L)).willReturn(Optional.of(garage));
            given(userRepository.findById(2L)).willReturn(Optional.of(garageOwner));

            Order mockOrder = new Order(new JSONObject()
                    .put("id", "order_biz").put("amount", 149900).put("currency", "INR"));
            given(razorpayService.createOrder(eq(149900), any())).willReturn(mockOrder);
            given(subscriptionRepository.save(any())).willAnswer(inv -> {
                Subscription s = inv.getArgument(0);
                s = Subscription.builder().id(104L).user(garageOwner).userRole(UserRole.GARAGE_OWNER)
                        .plan(s.getPlan()).status(s.getStatus()).billingCycle(s.getBillingCycle())
                        .amount(s.getAmount()).startsAt(s.getStartsAt()).expiresAt(s.getExpiresAt())
                        .razorpayOrderId(s.getRazorpayOrderId()).build();
                return s;
            });
            given(paymentRepository.save(any())).willAnswer(inv -> inv.getArgument(0));

            CreateOrderRequest req = new CreateOrderRequest(
                    SubscriptionPlan.PARTNER_BUSINESS, BillingCycle.MONTHLY, "20");
            svc.createSubscriptionOrder(2L, UserRole.GARAGE_OWNER, req);

            verify(razorpayService).createOrder(eq(149900), any());
        }
    }

    // ── verifySubscriptionPayment ─────────────────────────────────────────────

    @Nested @DisplayName("verifySubscriptionPayment")
    class VerifySubscriptionPayment {

        private VerifySubscriptionPaymentRequest validReq;

        @BeforeEach
        void setUpReq() {
            validReq = new VerifySubscriptionPaymentRequest(
                    "order_pending_xyz", "pay_abc123", "sig_xyz", "101");
        }

        @Test @DisplayName("valid payment activates subscription")
        void activatesOnValidCapture() {
            given(subscriptionRepository.findByIdAndUserId(101L, 1L))
                    .willReturn(Optional.of(pendingSubscription));
            given(razorpayService.verifySignature(
                    "order_pending_xyz", "pay_abc123", "sig_xyz")).willReturn(true);

            com.razorpay.Payment rzpPayment = mockRzpPayment(
                    "captured", "order_pending_xyz", 19900);
            given(razorpayService.fetchPayment("pay_abc123")).willReturn(rzpPayment);
            given(subscriptionRepository.save(any())).willReturn(pendingSubscription);
            given(paymentRepository.findByRazorpayOrderId("order_pending_xyz"))
                    .willReturn(Optional.empty());

            SubscriptionDto result = svc.verifySubscriptionPayment(1L, validReq);

            assertThat(result).isNotNull();
            verify(subscriptionRepository).save(argThat(s ->
                    s.getStatus() == SubscriptionStatus.ACTIVE
                    && s.getRazorpayPaymentId().equals("pay_abc123")));
        }

        @Test @DisplayName("invalid HMAC signature → 400, subscription stays PENDING")
        void rejectsInvalidSignature() {
            given(subscriptionRepository.findByIdAndUserId(101L, 1L))
                    .willReturn(Optional.of(pendingSubscription));
            given(razorpayService.verifySignature(
                    "order_pending_xyz", "pay_abc123", "sig_xyz")).willReturn(false);

            assertThatThrownBy(() -> svc.verifySubscriptionPayment(1L, validReq))
                    .isInstanceOf(ApiException.class)
                    .hasMessageContaining("Invalid payment signature");

            // Status must NOT have been mutated
            verify(subscriptionRepository, never()).save(any());
        }

        @Test @DisplayName("orderId mismatch → 400 (cross-order spoofing guard)")
        void rejectsOrderIdMismatch() {
            pendingSubscription.setRazorpayOrderId("order_different");
            given(subscriptionRepository.findByIdAndUserId(101L, 1L))
                    .willReturn(Optional.of(pendingSubscription));

            assertThatThrownBy(() -> svc.verifySubscriptionPayment(1L, validReq))
                    .isInstanceOf(ApiException.class)
                    .hasMessageContaining("Invalid payment details");
        }

        @Test @DisplayName("Razorpay status not captured → 400")
        void rejectsUncapturedPayment() {
            given(subscriptionRepository.findByIdAndUserId(101L, 1L))
                    .willReturn(Optional.of(pendingSubscription));
            given(razorpayService.verifySignature(any(), any(), any())).willReturn(true);

            com.razorpay.Payment rzpPayment = mockRzpPayment(
                    "authorized", "order_pending_xyz", 19900);
            given(razorpayService.fetchPayment("pay_abc123")).willReturn(rzpPayment);

            assertThatThrownBy(() -> svc.verifySubscriptionPayment(1L, validReq))
                    .isInstanceOf(ApiException.class)
                    .hasMessageContaining("authorized");
        }

        @Test @DisplayName("amount mismatch → 400 (tampered amount guard)")
        void rejectsAmountMismatch() {
            given(subscriptionRepository.findByIdAndUserId(101L, 1L))
                    .willReturn(Optional.of(pendingSubscription));
            given(razorpayService.verifySignature(any(), any(), any())).willReturn(true);

            // Razorpay returns different amount
            com.razorpay.Payment rzpPayment = mockRzpPayment(
                    "captured", "order_pending_xyz", 100); // wrong paise
            given(razorpayService.fetchPayment("pay_abc123")).willReturn(rzpPayment);

            assertThatThrownBy(() -> svc.verifySubscriptionPayment(1L, validReq))
                    .isInstanceOf(ApiException.class)
                    .hasMessageContaining("amount mismatch");
        }

        @Test @DisplayName("already ACTIVE → idempotent success")
        void idempotentIfAlreadyActive() {
            activeSubscription.setRazorpayOrderId("order_pending_xyz");
            given(subscriptionRepository.findByIdAndUserId(101L, 1L))
                    .willReturn(Optional.of(activeSubscription));

            // Should return without any Razorpay calls
            SubscriptionDto result = svc.verifySubscriptionPayment(1L, validReq);

            assertThat(result).isNotNull();
            verify(razorpayService, never()).verifySignature(any(), any(), any());
        }

        @Test @DisplayName("Razorpay API unavailable → 503")
        void gatewayUnavailable() {
            given(subscriptionRepository.findByIdAndUserId(101L, 1L))
                    .willReturn(Optional.of(pendingSubscription));
            given(razorpayService.verifySignature(any(), any(), any())).willReturn(true);
            given(razorpayService.fetchPayment("pay_abc123")).willReturn(null);

            assertThatThrownBy(() -> svc.verifySubscriptionPayment(1L, validReq))
                    .isInstanceOf(ApiException.class)
                    .satisfies(ex -> {
                        ApiException apiEx = (ApiException) ex;
                        assertThat(apiEx.getStatus().value()).isEqualTo(503);
                        assertThat(apiEx.getMessage()).contains("unavailable");
                    });
        }

        @Test @DisplayName("wrong userId → 404 (cross-user isolation)")
        void wrongUserNotFound() {
            given(subscriptionRepository.findByIdAndUserId(101L, 99L))
                    .willReturn(Optional.empty());

            var req = new VerifySubscriptionPaymentRequest(
                    "order_pending_xyz", "pay_abc123", "sig_xyz", "101");

            assertThatThrownBy(() -> svc.verifySubscriptionPayment(99L, req))
                    .isInstanceOf(ApiException.class)
                    .hasMessageContaining("Subscription not found");
        }
    }

    // ── cancelSubscription ────────────────────────────────────────────────────

    @Nested @DisplayName("cancelSubscription")
    class CancelSubscription {

        @Test @DisplayName("sets cancelAtPeriodEnd=true, does NOT immediately cancel")
        void setsMarkForCancellation() {
            given(subscriptionRepository.findById(100L))
                    .willReturn(Optional.of(activeSubscription));
            given(subscriptionRepository.save(any())).willReturn(activeSubscription);

            SubscriptionDto result = svc.cancelSubscription(100L, 1L, UserRole.USER);

            assertThat(result).isNotNull();
            verify(subscriptionRepository).save(argThat(s ->
                    s.isCancelAtPeriodEnd() && s.getCancelledAt() != null));
            // Status remains ACTIVE (not immediately cancelled)
            verify(subscriptionRepository).save(argThat(s ->
                    s.getStatus() == SubscriptionStatus.ACTIVE));
        }

        @Test @DisplayName("rejects when already cancelled")
        void rejectsAlreadyCancelled() {
            activeSubscription.setStatus(SubscriptionStatus.CANCELLED);
            given(subscriptionRepository.findById(100L))
                    .willReturn(Optional.of(activeSubscription));

            assertThatThrownBy(() -> svc.cancelSubscription(100L, 1L, UserRole.USER))
                    .isInstanceOf(ApiException.class)
                    .hasMessageContaining("already cancelled");
        }

        @Test @DisplayName("denies access to unrelated user")
        void deniesUnrelatedUser() {
            given(subscriptionRepository.findById(100L))
                    .willReturn(Optional.of(activeSubscription));

            assertThatThrownBy(() -> svc.cancelSubscription(100L, 99L, UserRole.USER))
                    .isInstanceOf(ApiException.class)
                    .hasMessageContaining("Unauthorized");
        }

        @Test @DisplayName("ADMIN can cancel any subscription")
        void adminCanCancelAny() {
            given(subscriptionRepository.findById(100L))
                    .willReturn(Optional.of(activeSubscription));
            given(subscriptionRepository.save(any())).willReturn(activeSubscription);

            // Should not throw
            assertThatCode(() -> svc.cancelSubscription(100L, 999L, UserRole.ADMIN))
                    .doesNotThrowAnyException();
        }

        @Test @DisplayName("404 when subscription not found")
        void notFound() {
            given(subscriptionRepository.findById(999L)).willReturn(Optional.empty());

            assertThatThrownBy(() -> svc.cancelSubscription(999L, 1L, UserRole.USER))
                    .isInstanceOf(ApiException.class)
                    .hasMessageContaining("Subscription not found");
        }
    }

    // ── getSubscription ───────────────────────────────────────────────────────

    @Nested @DisplayName("getSubscription")
    class GetSubscription {

        @Test @DisplayName("owner can read their own subscription")
        void ownerCanRead() {
            given(subscriptionRepository.findById(100L))
                    .willReturn(Optional.of(activeSubscription));

            SubscriptionDto result = svc.getSubscription(100L, 1L, UserRole.USER);
            assertThat(result.get_id()).isEqualTo("100");
        }

        @Test @DisplayName("ADMIN can read any subscription")
        void adminCanRead() {
            given(subscriptionRepository.findById(100L))
                    .willReturn(Optional.of(activeSubscription));

            assertThatCode(() -> svc.getSubscription(100L, 999L, UserRole.ADMIN))
                    .doesNotThrowAnyException();
        }

        @Test @DisplayName("denies unrelated user")
        void deniesUnrelated() {
            given(subscriptionRepository.findById(100L))
                    .willReturn(Optional.of(activeSubscription));

            assertThatThrownBy(() -> svc.getSubscription(100L, 99L, UserRole.USER))
                    .isInstanceOf(ApiException.class)
                    .hasMessageContaining("Unauthorized");
        }
    }

    // ── updateSubscriptionStatus (admin) ──────────────────────────────────────

    @Nested @DisplayName("updateSubscriptionStatus")
    class UpdateSubscriptionStatus {

        @Test @DisplayName("admin can update status to any value")
        void updatesStatus() {
            given(subscriptionRepository.findById(100L))
                    .willReturn(Optional.of(activeSubscription));
            given(subscriptionRepository.save(any())).willReturn(activeSubscription);

            svc.updateSubscriptionStatus(100L, SubscriptionStatus.EXPIRED);

            verify(subscriptionRepository).save(argThat(s ->
                    s.getStatus() == SubscriptionStatus.EXPIRED));
        }

        @Test @DisplayName("404 when subscription not found")
        void notFound() {
            given(subscriptionRepository.findById(999L)).willReturn(Optional.empty());

            assertThatThrownBy(() -> svc.updateSubscriptionStatus(999L, SubscriptionStatus.EXPIRED))
                    .isInstanceOf(ApiException.class)
                    .hasMessageContaining("Subscription not found");
        }
    }

    // ── activateByOrderId (webhook) ───────────────────────────────────────────

    @Nested @DisplayName("activateByOrderId")
    class ActivateByOrderId {

        @Test @DisplayName("activates PENDING subscription for given orderId")
        void activatesPending() {
            given(subscriptionRepository.findByRazorpayOrderIdAndStatus(
                    "order_pending_xyz", SubscriptionStatus.PENDING))
                    .willReturn(Optional.of(pendingSubscription));
            given(subscriptionRepository.save(any())).willReturn(pendingSubscription);

            svc.activateByOrderId("order_pending_xyz");

            verify(subscriptionRepository).save(argThat(s ->
                    s.getStatus() == SubscriptionStatus.ACTIVE));
        }

        @Test @DisplayName("no-op when no matching pending subscription")
        void noopWhenNotFound() {
            given(subscriptionRepository.findByRazorpayOrderIdAndStatus(
                    "order_missing", SubscriptionStatus.PENDING))
                    .willReturn(Optional.empty());

            // Must not throw
            assertThatCode(() -> svc.activateByOrderId("order_missing"))
                    .doesNotThrowAnyException();
            verify(subscriptionRepository, never()).save(any());
        }
    }

    // ── getAllSubscriptions (admin) — filtering and pagination ─────────────────

    @Nested @DisplayName("getAllSubscriptions")
    class GetAllSubscriptions {

        @Test @DisplayName("no filters → returns all subscriptions with correct pagination")
        void noFiltersReturnsAll() {
            org.springframework.data.domain.Page<Subscription> page =
                    new org.springframework.data.domain.PageImpl<>(
                            List.of(activeSubscription, pendingSubscription),
                            PageRequest.of(0, 20), 2);
            given(subscriptionRepository.findAllFiltered(null, null, null,
                    PageRequest.of(0, 20, Sort.by(Sort.Direction.DESC, "createdAt"))))
                    .willReturn(page);
            given(subscriptionRepository.countAndRevenueByStatus()).willReturn(List.of());
            given(subscriptionRepository.countActiveByPlan()).willReturn(List.of());

            AllSubscriptionsResponse resp =
                    svc.getAllSubscriptions(null, null, null, 1, 20);

            assertThat(resp.getPagination().getTotal()).isEqualTo(2);
            assertThat(resp.getPagination().getPage()).isEqualTo(1);
            assertThat(resp.getPagination().getLimit()).isEqualTo(20);
            assertThat(resp.getPagination().getPages()).isEqualTo(1);
            assertThat(resp.getSubscriptions()).hasSize(2);
        }

        @Test @DisplayName("status filter ACTIVE is passed to repository as enum")
        void statusFilterPushedToDb() {
            org.springframework.data.domain.Page<Subscription> page =
                    new org.springframework.data.domain.PageImpl<>(
                            List.of(activeSubscription),
                            PageRequest.of(0, 20), 1);
            given(subscriptionRepository.findAllFiltered(
                    eq(SubscriptionStatus.ACTIVE), eq(null), eq(null),
                    any(org.springframework.data.domain.Pageable.class)))
                    .willReturn(page);
            given(subscriptionRepository.countAndRevenueByStatus()).willReturn(List.of());
            given(subscriptionRepository.countActiveByPlan()).willReturn(List.of());

            AllSubscriptionsResponse resp =
                    svc.getAllSubscriptions("ACTIVE", null, null, 1, 20);

            assertThat(resp.getPagination().getTotal()).isEqualTo(1);
            assertThat(resp.getSubscriptions()).hasSize(1);
            assertThat(resp.getSubscriptions().get(0).getStatus())
                    .isEqualTo(SubscriptionStatus.ACTIVE);
        }

        @Test @DisplayName("plan filter DRIVER_PRO is passed to repository as enum")
        void planFilterPushedToDb() {
            org.springframework.data.domain.Page<Subscription> page =
                    new org.springframework.data.domain.PageImpl<>(
                            List.of(activeSubscription),
                            PageRequest.of(0, 20), 1);
            given(subscriptionRepository.findAllFiltered(
                    eq(null), eq(SubscriptionPlan.DRIVER_PRO), eq(null),
                    any(org.springframework.data.domain.Pageable.class)))
                    .willReturn(page);
            given(subscriptionRepository.countAndRevenueByStatus()).willReturn(List.of());
            given(subscriptionRepository.countActiveByPlan()).willReturn(List.of());

            AllSubscriptionsResponse resp =
                    svc.getAllSubscriptions(null, "DRIVER_PRO", null, 1, 20);

            assertThat(resp.getPagination().getTotal()).isEqualTo(1);
        }

        @Test @DisplayName("combined status=ACTIVE and plan=DRIVER_PRO both passed to repository")
        void combinedFilters() {
            org.springframework.data.domain.Page<Subscription> page =
                    new org.springframework.data.domain.PageImpl<>(
                            List.of(activeSubscription),
                            PageRequest.of(0, 20), 1);
            given(subscriptionRepository.findAllFiltered(
                    eq(SubscriptionStatus.ACTIVE), eq(SubscriptionPlan.DRIVER_PRO), eq(null),
                    any(org.springframework.data.domain.Pageable.class)))
                    .willReturn(page);
            given(subscriptionRepository.countAndRevenueByStatus()).willReturn(List.of());
            given(subscriptionRepository.countActiveByPlan()).willReturn(List.of());

            AllSubscriptionsResponse resp =
                    svc.getAllSubscriptions("ACTIVE", "DRIVER_PRO", null, 1, 20);

            assertThat(resp.getSubscriptions()).hasSize(1);
            verify(subscriptionRepository).findAllFiltered(
                    eq(SubscriptionStatus.ACTIVE), eq(SubscriptionPlan.DRIVER_PRO), eq(null),
                    any(org.springframework.data.domain.Pageable.class));
        }

        @Test @DisplayName("empty result set → returns empty list with zero total")
        void emptyResults() {
            org.springframework.data.domain.Page<Subscription> empty =
                    new org.springframework.data.domain.PageImpl<>(
                            List.of(),
                            PageRequest.of(0, 20), 0);
            given(subscriptionRepository.findAllFiltered(
                    eq(SubscriptionStatus.EXPIRED), eq(null), eq(null),
                    any(org.springframework.data.domain.Pageable.class)))
                    .willReturn(empty);
            given(subscriptionRepository.countAndRevenueByStatus()).willReturn(List.of());
            given(subscriptionRepository.countActiveByPlan()).willReturn(List.of());

            AllSubscriptionsResponse resp =
                    svc.getAllSubscriptions("EXPIRED", null, null, 1, 20);

            assertThat(resp.getSubscriptions()).isEmpty();
            assertThat(resp.getPagination().getTotal()).isZero();
            assertThat(resp.getPagination().getPages()).isZero();
        }

        @Test @DisplayName("second page returns correct page number")
        void secondPage() {
            org.springframework.data.domain.Page<Subscription> page2 =
                    new org.springframework.data.domain.PageImpl<>(
                            List.of(pendingSubscription),
                            PageRequest.of(1, 1), 2);  // page index 1 of size 1, total 2
            given(subscriptionRepository.findAllFiltered(
                    eq(null), eq(null), eq(null),
                    any(org.springframework.data.domain.Pageable.class)))
                    .willReturn(page2);
            given(subscriptionRepository.countAndRevenueByStatus()).willReturn(List.of());
            given(subscriptionRepository.countActiveByPlan()).willReturn(List.of());

            AllSubscriptionsResponse resp =
                    svc.getAllSubscriptions(null, null, null, 2, 1);

            assertThat(resp.getPagination().getPage()).isEqualTo(2);
            assertThat(resp.getPagination().getLimit()).isEqualTo(1);
            assertThat(resp.getPagination().getTotal()).isEqualTo(2);
            assertThat(resp.getPagination().getPages()).isEqualTo(2);
        }

        @Test @DisplayName("invalid status string → 400")
        void invalidStatusThrows() {
            assertThatThrownBy(() ->
                    svc.getAllSubscriptions("BOGUS_STATUS", null, null, 1, 20))
                    .isInstanceOf(ApiException.class)
                    .hasMessageContaining("Invalid status filter");
        }

        @Test @DisplayName("invalid plan string → 400")
        void invalidPlanThrows() {
            assertThatThrownBy(() ->
                    svc.getAllSubscriptions(null, "NONEXISTENT_PLAN", null, 1, 20))
                    .isInstanceOf(ApiException.class)
                    .hasMessageContaining("Invalid plan filter");
        }

        @Test @DisplayName("statistics are populated from repository aggregate queries")
        void statisticsPopulated() {
            org.springframework.data.domain.Page<Subscription> empty =
                    new org.springframework.data.domain.PageImpl<>(
                            List.of(), PageRequest.of(0, 20), 0);
            given(subscriptionRepository.findAllFiltered(any(), any(), any(), any()))
                    .willReturn(empty);

            Object[] statusRow = new Object[]{"ACTIVE", 5L, 995.0};
            Object[] planRow   = new Object[]{"DRIVER_PRO", 3L};
            given(subscriptionRepository.countAndRevenueByStatus())
                    .willReturn(new java.util.ArrayList<>(java.util.Collections.singletonList(statusRow)));
            given(subscriptionRepository.countActiveByPlan())
                    .willReturn(new java.util.ArrayList<>(java.util.Collections.singletonList(planRow)));

            AllSubscriptionsResponse resp =
                    svc.getAllSubscriptions(null, null, null, 1, 20);

            assertThat(resp.getStatistics().getStatusBreakdown()).hasSize(1);
            assertThat(resp.getStatistics().getStatusBreakdown().get(0).get_id())
                    .isEqualTo("ACTIVE");
            assertThat(resp.getStatistics().getStatusBreakdown().get(0).getCount())
                    .isEqualTo(5L);
            assertThat(resp.getStatistics().getPlanBreakdown()).hasSize(1);
            assertThat(resp.getStatistics().getPlanBreakdown().get(0).get_id())
                    .isEqualTo("DRIVER_PRO");
        }
    }

    // ── Subscription lifecycle isolation ──────────────────────────────────────

    @Nested @DisplayName("Subscription lifecycle isolation")
    class LifecycleIsolation {

        @Test @DisplayName("PENDING subscription does not activate until verified payment")
        void pendingDoesNotActivate() {
            // A PENDING subscription exists but no verification has occurred
            // getMySubscription should still show it as PENDING, not ACTIVE
            given(subscriptionRepository.findActiveOrPendingByUserId(1L))
                    .willReturn(List.of(pendingSubscription));

            MySubscriptionResponse resp = svc.getMySubscription(1L, UserRole.USER);

            assertThat(resp.getStatus()).isEqualTo(SubscriptionStatus.PENDING);
            assertThat(resp.getIsFree()).isFalse();
        }

        @Test @DisplayName("FAILED payment: subscription stays PENDING — verify rejects non-PENDING state")
        void failedPaymentSubscriptionStaysPending() {
            // After a failed payment, subscription remains PENDING — it should be verifiable
            // A subsequent "failed" Razorpay status would be caught at verifySubscriptionPayment
            given(subscriptionRepository.findByIdAndUserId(101L, 1L))
                    .willReturn(Optional.of(pendingSubscription));
            given(razorpayService.verifySignature(any(), any(), any())).willReturn(true);

            // Razorpay says "failed" for this payment
            com.razorpay.Payment failedRzpPayment;
            try {
                org.json.JSONObject json = new org.json.JSONObject()
                        .put("id", "pay_failed_abc")
                        .put("status", "failed")
                        .put("order_id", "order_pending_xyz")
                        .put("amount", 19900)
                        .put("currency", "INR");
                failedRzpPayment = new com.razorpay.Payment(json);
            } catch (Exception e) { throw new RuntimeException(e); }

            given(razorpayService.fetchPayment("pay_abc123"))
                    .willReturn(failedRzpPayment);

            var req = new VerifySubscriptionPaymentRequest(
                    "order_pending_xyz", "pay_abc123", "sig_xyz", "101");

            assertThatThrownBy(() -> svc.verifySubscriptionPayment(1L, req))
                    .isInstanceOf(ApiException.class)
                    .hasMessageContaining("failed");

            // Subscription status must remain PENDING
            verify(subscriptionRepository, never()).save(any());
        }

        @Test @DisplayName("non-PENDING subscription status rejects verification")
        void nonPendingRejectedFromVerification() {
            Subscription cancelled = Subscription.builder()
                    .id(102L).user(user).userRole(UserRole.USER)
                    .plan(SubscriptionPlan.DRIVER_PRO)
                    .status(SubscriptionStatus.CANCELLED)
                    .billingCycle(BillingCycle.MONTHLY)
                    .amount(new BigDecimal("199.00"))
                    .startsAt(LocalDateTime.now().minusMonths(2))
                    .expiresAt(LocalDateTime.now().minusDays(5))
                    .razorpayOrderId("order_xyz")
                    .build();

            given(subscriptionRepository.findByIdAndUserId(102L, 1L))
                    .willReturn(Optional.of(cancelled));

            var req = new VerifySubscriptionPaymentRequest(
                    "order_xyz", "pay_abc123", "sig_xyz", "102");

            assertThatThrownBy(() -> svc.verifySubscriptionPayment(1L, req))
                    .isInstanceOf(ApiException.class)
                    .hasMessageContaining("verifiable state");

            verify(subscriptionRepository, never()).save(any());
        }

        @Test @DisplayName("wrong orderId in verification → 400 (cross-order spoofing guard)")
        void wrongOrderIdRejected() {
            given(subscriptionRepository.findByIdAndUserId(101L, 1L))
                    .willReturn(Optional.of(pendingSubscription)); // has "order_pending_xyz"

            var req = new VerifySubscriptionPaymentRequest(
                    "order_WRONG_XYZ", "pay_abc123", "sig_xyz", "101");

            assertThatThrownBy(() -> svc.verifySubscriptionPayment(1L, req))
                    .isInstanceOf(ApiException.class)
                    .hasMessageContaining("Invalid payment details");

            verify(subscriptionRepository, never()).save(any());
        }

        @Test @DisplayName("wrong amount in Razorpay response → subscription not activated")
        void wrongAmountRejected() {
            given(subscriptionRepository.findByIdAndUserId(101L, 1L))
                    .willReturn(Optional.of(pendingSubscription));
            given(razorpayService.verifySignature(any(), any(), any())).willReturn(true);

            // Razorpay returns different amount (tamper attack)
            given(razorpayService.fetchPayment("pay_abc123"))
                    .willReturn(mockRzpPayment("captured", "order_pending_xyz", 100));

            var req = new VerifySubscriptionPaymentRequest(
                    "order_pending_xyz", "pay_abc123", "sig_xyz", "101");

            assertThatThrownBy(() -> svc.verifySubscriptionPayment(1L, req))
                    .isInstanceOf(ApiException.class)
                    .hasMessageContaining("amount mismatch");

            verify(subscriptionRepository, never()).save(any());
        }

        @Test @DisplayName("duplicate verification: idempotent — returns without calling Razorpay")
        void duplicateVerificationIsIdempotent() {
            activeSubscription.setRazorpayOrderId("order_pending_xyz");
            given(subscriptionRepository.findByIdAndUserId(100L, 1L))
                    .willReturn(Optional.of(activeSubscription)); // already ACTIVE

            var req = new VerifySubscriptionPaymentRequest(
                    "order_pending_xyz", "pay_abc123", "sig_xyz", "100");

            SubscriptionDto result = svc.verifySubscriptionPayment(1L, req);

            assertThat(result).isNotNull();
            verify(razorpayService, never()).verifySignature(any(), any(), any());
            verify(razorpayService, never()).fetchPayment(any());
            verify(subscriptionRepository, never()).save(any());
        }

        @Test @DisplayName("cross-user order manipulation → 404 (cross-user isolation)")
        void crossUserIsolation() {
            // userId=99 tries to verify subscription that belongs to userId=1
            given(subscriptionRepository.findByIdAndUserId(101L, 99L))
                    .willReturn(Optional.empty()); // different userId → not found

            var req = new VerifySubscriptionPaymentRequest(
                    "order_pending_xyz", "pay_abc123", "sig_xyz", "101");

            assertThatThrownBy(() -> svc.verifySubscriptionPayment(99L, req))
                    .isInstanceOf(ApiException.class)
                    .hasMessageContaining("Subscription not found");
        }
    }

    // ── Helper ────────────────────────────────────────────────────────────────

    private com.razorpay.Payment mockRzpPayment(String status, String orderId, int amountPaise) {
        try {
            JSONObject json = new JSONObject()
                    .put("id", "pay_abc123")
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