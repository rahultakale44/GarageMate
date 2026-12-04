package com.garagemate.api.domain.subscription;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.garagemate.api.config.TestSecurityConfig;
import com.garagemate.api.domain.subscription.dto.*;
import com.garagemate.api.domain.user.UserRole;
import com.garagemate.api.exception.ApiException;
import com.garagemate.api.security.JwtAuthenticationFilter;
import com.garagemate.api.security.UserPrincipal;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.FilterType;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

import static org.mockito.ArgumentMatchers.*;
import static org.mockito.BDDMockito.given;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@WebMvcTest(
    controllers = SubscriptionController.class,
    excludeFilters = @ComponentScan.Filter(
        type = FilterType.ASSIGNABLE_TYPE,
        classes = JwtAuthenticationFilter.class
    )
)
@Import(TestSecurityConfig.class)
@DisplayName("SubscriptionController (web layer)")
class SubscriptionControllerTest {

    @Autowired MockMvc mockMvc;
    @Autowired ObjectMapper objectMapper;
    @MockBean  SubscriptionService subscriptionService;

    private SubscriptionDto sampleDto;
    private MySubscriptionResponse freeUserResponse;
    private MySubscriptionResponse proUserResponse;

    @BeforeEach
    void setUp() {
        sampleDto = SubscriptionDto.builder()
                ._id("100")
                .plan(SubscriptionPlan.DRIVER_PRO)
                .status(SubscriptionStatus.ACTIVE)
                .billingInterval(BillingCycle.MONTHLY)
                .amount(new BigDecimal("199.00"))
                .currentPeriodStart(LocalDateTime.now().minusDays(5))
                .currentPeriodEnd(LocalDateTime.now().plusDays(25))
                .cancelAtPeriodEnd(false)
                .build();

        freeUserResponse = MySubscriptionResponse.builder()
                .subscription(null)
                .plan(SubscriptionPlan.DRIVER_FREE)
                .status(SubscriptionStatus.ACTIVE)
                .isFree(true)
                .build();

        proUserResponse = MySubscriptionResponse.builder()
                .subscription(sampleDto)
                .plan(SubscriptionPlan.DRIVER_PRO)
                .status(SubscriptionStatus.ACTIVE)
                .isFree(false)
                .build();
    }

    // ── GET /api/subscriptions/plans ──────────────────────────────────────────

    @Test @DisplayName("GET /api/subscriptions/plans → 200 for USER")
    void getPlansUser() throws Exception {
        setUserPrincipal();
        PlanDto plan = new PlanDto("DRIVER_PRO", "Driver Pro",
                new PlanDto.PricingDto(199, 1999), List.of("All Free features"));
        given(subscriptionService.getAvailablePlans(UserRole.USER)).willReturn(List.of(plan));

        mockMvc.perform(get("/api/subscriptions/plans"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].id").value("DRIVER_PRO"))
                .andExpect(jsonPath("$.data[0].pricing.monthly").value(199));
    }

    @Test @DisplayName("GET /api/subscriptions/plans → 403 when not authenticated")
    void getPlansForbiddenUnauthenticated() throws Exception {
        SecurityContextHolder.clearContext();
        mockMvc.perform(get("/api/subscriptions/plans"))
                .andExpect(status().isForbidden());
    }

    // ── GET /api/subscriptions/my ─────────────────────────────────────────────

    @Test @DisplayName("GET /api/subscriptions/my → 200 for free user")
    void getMySubscriptionFreeUser() throws Exception {
        setUserPrincipal();
        given(subscriptionService.getMySubscription(1L, UserRole.USER))
                .willReturn(freeUserResponse);

        mockMvc.perform(get("/api/subscriptions/my"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.isFree").value(true))
                .andExpect(jsonPath("$.data.plan").value("DRIVER_FREE"))
                .andExpect(jsonPath("$.data.subscription").doesNotExist());
    }

    @Test @DisplayName("GET /api/subscriptions/my → 200 for pro user")
    void getMySubscriptionProUser() throws Exception {
        setUserPrincipal();
        given(subscriptionService.getMySubscription(1L, UserRole.USER))
                .willReturn(proUserResponse);

        mockMvc.perform(get("/api/subscriptions/my"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.isFree").value(false))
                .andExpect(jsonPath("$.data.plan").value("DRIVER_PRO"))
                .andExpect(jsonPath("$.data.subscription._id").value("100"));
    }

    // ── POST /api/subscriptions/create-order ──────────────────────────────────

    @Test @DisplayName("POST /api/subscriptions/create-order → 201 for USER")
    void createSubscriptionOrder() throws Exception {
        setUserPrincipal();
        CreateSubscriptionOrderResponse resp = CreateSubscriptionOrderResponse.builder()
                .orderId("order_xyz").amount(19900L).currency("INR").subscriptionId("100").build();
        given(subscriptionService.createSubscriptionOrder(eq(1L), eq(UserRole.USER), any()))
                .willReturn(resp);

        mockMvc.perform(post("/api/subscriptions/create-order")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"plan\":\"DRIVER_PRO\",\"billingInterval\":\"MONTHLY\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.orderId").value("order_xyz"))
                .andExpect(jsonPath("$.data.amount").value(19900))
                .andExpect(jsonPath("$.data.subscriptionId").value("100"));
    }

    @Test @DisplayName("POST /api/subscriptions/create-order → 422 when plan missing")
    void createOrderMissingPlan() throws Exception {
        setUserPrincipal();
        mockMvc.perform(post("/api/subscriptions/create-order")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"billingInterval\":\"MONTHLY\"}"))
                .andExpect(status().isUnprocessableEntity());
    }

    @Test @DisplayName("POST /api/subscriptions/create-order → 403 when already active")
    void createOrderAlreadyActive() throws Exception {
        setUserPrincipal();
        given(subscriptionService.createSubscriptionOrder(eq(1L), eq(UserRole.USER), any()))
                .willThrow(ApiException.badRequest("already have an active subscription"));

        mockMvc.perform(post("/api/subscriptions/create-order")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"plan\":\"DRIVER_PRO\",\"billingInterval\":\"MONTHLY\"}"))
                .andExpect(status().isBadRequest());
    }

    // ── POST /api/subscriptions/verify-payment ────────────────────────────────

    @Test @DisplayName("POST /api/subscriptions/verify-payment → 200 on valid payment")
    void verifyPayment() throws Exception {
        setUserPrincipal();
        SubscriptionDto activatedDto = SubscriptionDto.builder()
                ._id("100").plan(SubscriptionPlan.DRIVER_PRO)
                .status(SubscriptionStatus.ACTIVE).build();
        given(subscriptionService.verifySubscriptionPayment(eq(1L), any()))
                .willReturn(activatedDto);

        mockMvc.perform(post("/api/subscriptions/verify-payment")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"orderId\":\"order_xyz\",\"paymentId\":\"pay_abc\"," +
                                 "\"signature\":\"sig123\",\"subscriptionId\":\"100\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("ACTIVE"));
    }

    @Test @DisplayName("POST /api/subscriptions/verify-payment → 400 on invalid signature")
    void verifyPaymentBadSig() throws Exception {
        setUserPrincipal();
        given(subscriptionService.verifySubscriptionPayment(eq(1L), any()))
                .willThrow(ApiException.badRequest("Invalid payment signature"));

        mockMvc.perform(post("/api/subscriptions/verify-payment")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"orderId\":\"order_xyz\",\"paymentId\":\"pay_abc\"," +
                                 "\"signature\":\"badsig\",\"subscriptionId\":\"100\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.success").value(false));
    }

    @Test @DisplayName("POST /api/subscriptions/verify-payment → 422 when subscriptionId missing")
    void verifyPaymentMissingId() throws Exception {
        setUserPrincipal();
        mockMvc.perform(post("/api/subscriptions/verify-payment")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"orderId\":\"order_xyz\",\"paymentId\":\"pay_abc\"," +
                                 "\"signature\":\"sig123\"}"))
                .andExpect(status().isUnprocessableEntity());
    }

    // ── POST /api/subscriptions/:id/cancel ───────────────────────────────────

    @Test @DisplayName("POST /api/subscriptions/100/cancel → 200 for owner")
    void cancelSubscription() throws Exception {
        setUserPrincipal();
        SubscriptionDto cancelledDto = SubscriptionDto.builder()
                ._id("100").status(SubscriptionStatus.ACTIVE)
                .cancelAtPeriodEnd(true).build();
        given(subscriptionService.cancelSubscription(100L, 1L, UserRole.USER))
                .willReturn(cancelledDto);

        mockMvc.perform(post("/api/subscriptions/100/cancel"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.cancelAtPeriodEnd").value(true));
    }

    @Test @DisplayName("POST /api/subscriptions/100/cancel → 403 for unrelated user")
    void cancelSubscriptionForbidden() throws Exception {
        setUserPrincipal();
        given(subscriptionService.cancelSubscription(100L, 1L, UserRole.USER))
                .willThrow(ApiException.forbidden("Unauthorized to cancel this subscription"));

        mockMvc.perform(post("/api/subscriptions/100/cancel"))
                .andExpect(status().isForbidden());
    }

    // ── GET /api/subscriptions (admin) ────────────────────────────────────────

    @Test @DisplayName("GET /api/subscriptions → 200 for ADMIN")
    void getAllSubscriptionsAdmin() throws Exception {
        setAdminPrincipal();
        AllSubscriptionsResponse resp = AllSubscriptionsResponse.builder()
                .subscriptions(List.of(sampleDto))
                .pagination(AllSubscriptionsResponse.PaginationDto.builder()
                        .total(1).page(1).limit(20).pages(1).build())
                .statistics(AllSubscriptionsResponse.StatisticsDto.builder()
                        .statusBreakdown(List.of()).planBreakdown(List.of()).build())
                .build();
        given(subscriptionService.getAllSubscriptions(null, null, null, 1, 20))
                .willReturn(resp);

        mockMvc.perform(get("/api/subscriptions"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.subscriptions[0]._id").value("100"))
                .andExpect(jsonPath("$.data.pagination.total").value(1));
    }

    @Test @DisplayName("GET /api/subscriptions → 403 for non-admin")
    void getAllSubscriptionsForbiddenForUser() throws Exception {
        setUserPrincipal();
        mockMvc.perform(get("/api/subscriptions"))
                .andExpect(status().isForbidden());
    }

    // ── GET /api/subscriptions/:id ────────────────────────────────────────────

    @Test @DisplayName("GET /api/subscriptions/100 → 200 for owner")
    void getSubscription() throws Exception {
        setUserPrincipal();
        given(subscriptionService.getSubscription(100L, 1L, UserRole.USER))
                .willReturn(sampleDto);

        mockMvc.perform(get("/api/subscriptions/100"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data._id").value("100"))
                .andExpect(jsonPath("$.data.status").value("ACTIVE"));
    }

    @Test @DisplayName("GET /api/subscriptions/100 → 403 for unrelated user")
    void getSubscriptionForbidden() throws Exception {
        setUserPrincipal();
        given(subscriptionService.getSubscription(100L, 1L, UserRole.USER))
                .willThrow(ApiException.forbidden("Unauthorized to view this subscription"));

        mockMvc.perform(get("/api/subscriptions/100"))
                .andExpect(status().isForbidden());
    }

    @Test @DisplayName("GET /api/subscriptions/999 → 404 when not found")
    void getSubscriptionNotFound() throws Exception {
        setUserPrincipal();
        given(subscriptionService.getSubscription(999L, 1L, UserRole.USER))
                .willThrow(ApiException.notFound("Subscription not found"));

        mockMvc.perform(get("/api/subscriptions/999"))
                .andExpect(status().isNotFound());
    }

    // ── PATCH /api/subscriptions/:id/status (admin) ───────────────────────────

    @Test @DisplayName("PATCH /api/subscriptions/100/status → 200 for ADMIN")
    void updateStatusAdmin() throws Exception {
        setAdminPrincipal();
        SubscriptionDto expiredDto = SubscriptionDto.builder()
                ._id("100").status(SubscriptionStatus.EXPIRED).build();
        given(subscriptionService.updateSubscriptionStatus(100L, SubscriptionStatus.EXPIRED))
                .willReturn(expiredDto);

        mockMvc.perform(patch("/api/subscriptions/100/status")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"EXPIRED\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("EXPIRED"));
    }

    @Test @DisplayName("PATCH /api/subscriptions/100/status → 403 for USER")
    void updateStatusForbiddenForUser() throws Exception {
        setUserPrincipal();
        mockMvc.perform(patch("/api/subscriptions/100/status")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"EXPIRED\"}"))
                .andExpect(status().isForbidden());
    }

    @Test @DisplayName("PATCH /api/subscriptions/100/status → 422 when status missing")
    void updateStatusMissingBody() throws Exception {
        setAdminPrincipal();
        mockMvc.perform(patch("/api/subscriptions/100/status")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isUnprocessableEntity());
    }

    // ── Helpers ────────────────────────────────────────────────────────────────

    private void setUserPrincipal() {
        UserPrincipal p = UserPrincipal.builder()
                .userId(1L).email("alice@test.com").role(UserRole.USER).build();
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(p, null,
                        List.of(new SimpleGrantedAuthority("ROLE_USER"))));
    }

    private void setOwnerPrincipal() {
        UserPrincipal p = UserPrincipal.builder()
                .userId(2L).email("owner@test.com").role(UserRole.GARAGE_OWNER).build();
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(p, null,
                        List.of(new SimpleGrantedAuthority("ROLE_GARAGE_OWNER"))));
    }

    private void setAdminPrincipal() {
        UserPrincipal p = UserPrincipal.builder()
                .userId(99L).email("admin@test.com").role(UserRole.ADMIN).build();
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(p, null,
                        List.of(new SimpleGrantedAuthority("ROLE_ADMIN"))));
    }
}
