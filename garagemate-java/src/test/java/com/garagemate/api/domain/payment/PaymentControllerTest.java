package com.garagemate.api.domain.payment;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.garagemate.api.config.TestSecurityConfig;
import com.garagemate.api.domain.payment.dto.*;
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
import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.doThrow;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@WebMvcTest(
    controllers = PaymentController.class,
    excludeFilters = @ComponentScan.Filter(
        type = FilterType.ASSIGNABLE_TYPE,
        classes = JwtAuthenticationFilter.class
    )
)
@Import(TestSecurityConfig.class)
@DisplayName("PaymentController (web layer)")
class PaymentControllerTest {

    @Autowired MockMvc mockMvc;
    @Autowired ObjectMapper objectMapper;
    @MockBean  PaymentService paymentService;

    private PaymentDto samplePaymentDto;
    private CreateOrderResponse sampleOrder;

    @BeforeEach
    void setUp() {
        samplePaymentDto = PaymentDto.builder()
                ._id("300")
                .type(PaymentType.BOOKING_FEE)
                .amount(new BigDecimal("99.00"))
                .status(PaymentStatus.SUCCESS)
                .build();

        sampleOrder = CreateOrderResponse.builder()
                .orderId("order_xyz")
                .amount(9900L)
                .currency("INR")
                .paymentId("300")
                .build();
    }

    // ── POST /api/payments/create-booking-order ───────────────────────────────

    @Test @DisplayName("POST /api/payments/create-booking-order → 200 for USER")
    void createBookingOrder() throws Exception {
        setUserPrincipal();
        given(paymentService.createBookingOrder(eq(1L), eq("100")))
                .willReturn(sampleOrder);

        mockMvc.perform(post("/api/payments/create-booking-order")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"requestId\":\"100\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.orderId").value("order_xyz"))
                .andExpect(jsonPath("$.data.amount").value(9900))
                .andExpect(jsonPath("$.data.paymentId").value("300"));
    }

    @Test @DisplayName("POST /api/payments/create-booking-order → 403 for GARAGE_OWNER")
    void createBookingOrderWrongRole() throws Exception {
        setOwnerPrincipal();
        mockMvc.perform(post("/api/payments/create-booking-order")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"requestId\":\"100\"}"))
                .andExpect(status().isForbidden());
    }

    @Test @DisplayName("POST /api/payments/create-booking-order → 422 when requestId missing")
    void createBookingOrderMissingId() throws Exception {
        setUserPrincipal();
        mockMvc.perform(post("/api/payments/create-booking-order")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isUnprocessableEntity());
    }

    // ── POST /api/payments/verify ─────────────────────────────────────────────

    @Test @DisplayName("POST /api/payments/verify → 200 on valid signature")
    void verifyPayment() throws Exception {
        setUserPrincipal();
        given(paymentService.verifyPayment(eq(1L), any(VerifyPaymentRequest.class)))
                .willReturn(samplePaymentDto);

        mockMvc.perform(post("/api/payments/verify")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"orderId\":\"order_xyz\",\"paymentId\":\"pay_abc\"," +
                                 "\"signature\":\"sig123\",\"paymentDbId\":\"300\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data._id").value("300"))
                .andExpect(jsonPath("$.data.status").value("SUCCESS"));
    }

    @Test @DisplayName("POST /api/payments/verify → 400 on invalid signature")
    void verifyPaymentBadSignature() throws Exception {
        setUserPrincipal();
        given(paymentService.verifyPayment(eq(1L), any()))
                .willThrow(ApiException.badRequest("Invalid payment signature"));

        mockMvc.perform(post("/api/payments/verify")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"orderId\":\"order_xyz\",\"paymentId\":\"pay_abc\"," +
                                 "\"signature\":\"badsig\",\"paymentDbId\":\"300\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.success").value(false));
    }

    // ── POST /api/payments/webhook ────────────────────────────────────────────

    @Test @DisplayName("POST /api/payments/webhook → 200 valid signature")
    void webhookValid() throws Exception {
        // No auth principal needed — webhook is public
        mockMvc.perform(post("/api/payments/webhook")
                        .contentType(MediaType.APPLICATION_JSON)
                        .header("x-razorpay-signature", "valid_sig")
                        .content("{\"event\":\"payment.captured\",\"payload\":{}}"))
                .andExpect(status().isOk());
    }

    @Test @DisplayName("POST /api/payments/webhook → 400 missing signature header")
    void webhookMissingSignature() throws Exception {
        mockMvc.perform(post("/api/payments/webhook")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"event\":\"payment.captured\"}"))
                .andExpect(status().isBadRequest());
    }

    @Test @DisplayName("POST /api/payments/webhook → 400 invalid signature")
    void webhookInvalidSignature() throws Exception {
        doThrow(ApiException.badRequest("Invalid webhook signature"))
                .when(paymentService).handleWebhook(any(), eq("bad_sig"));

        mockMvc.perform(post("/api/payments/webhook")
                        .contentType(MediaType.APPLICATION_JSON)
                        .header("x-razorpay-signature", "bad_sig")
                        .content("{\"event\":\"payment.captured\",\"payload\":{}}"))
                .andExpect(status().isBadRequest());
    }

    // ── GET /api/payments/my ──────────────────────────────────────────────────

    @Test @DisplayName("GET /api/payments/my → 200 for USER")
    void getMyPayments() throws Exception {
        setUserPrincipal();
        given(paymentService.getMyPayments(1L)).willReturn(List.of(samplePaymentDto));

        mockMvc.perform(get("/api/payments/my"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0]._id").value("300"));
    }

    // ── GET /api/payments/garage ──────────────────────────────────────────────

    @Test @DisplayName("GET /api/payments/garage → 200 for GARAGE_OWNER")
    void getGaragePayments() throws Exception {
        setOwnerPrincipal();
        GaragePaymentSummaryDto summary = GaragePaymentSummaryDto.builder()
                .payments(List.of(samplePaymentDto))
                .totalEarnings(new BigDecimal("99.00"))
                .build();
        given(paymentService.getGaragePayments(2L)).willReturn(summary);

        mockMvc.perform(get("/api/payments/garage"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalEarnings").value(99.0))
                .andExpect(jsonPath("$.data.payments[0]._id").value("300"));
    }

    @Test @DisplayName("GET /api/payments/garage → 403 for USER")
    void getGaragePaymentsWrongRole() throws Exception {
        setUserPrincipal();
        mockMvc.perform(get("/api/payments/garage"))
                .andExpect(status().isForbidden());
    }

    // ── POST /api/payments/demo/create-order ─────────────────────────────────

    @Test @DisplayName("POST /api/payments/demo/create-order → 200 for USER")
    void createDemoOrder() throws Exception {
        setUserPrincipal();
        CreateOrderResponse demoOrder = CreateOrderResponse.builder()
                .orderId("demo_order_xyz").amount(9900L).currency("INR")
                .paymentId("400").isDemoMode(true).build();
        given(paymentService.createDemoBookingOrder(eq(1L), eq("100")))
                .willReturn(demoOrder);

        mockMvc.perform(post("/api/payments/demo/create-order")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"requestId\":\"100\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.isDemoMode").value(true))
                .andExpect(jsonPath("$.data.paymentId").value("400"));
    }

    @Test @DisplayName("POST /api/payments/demo/create-order → 403 when demo disabled")
    void createDemoOrderDisabled() throws Exception {
        setUserPrincipal();
        given(paymentService.createDemoBookingOrder(eq(1L), eq("100")))
                .willThrow(ApiException.forbidden("Demo payments are only available in demo mode"));

        mockMvc.perform(post("/api/payments/demo/create-order")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"requestId\":\"100\"}"))
                .andExpect(status().isForbidden());
    }

    // ── POST /api/payments/demo/confirm ──────────────────────────────────────

    @Test @DisplayName("POST /api/payments/demo/confirm → 200")
    void confirmDemo() throws Exception {
        setUserPrincipal();
        PaymentDto demoDto = PaymentDto.builder()
                ._id("400").status(PaymentStatus.DEMO_PAID)
                .type(PaymentType.DEMO_BOOKING_FEE)
                .amount(new BigDecimal("99.00")).build();
        given(paymentService.confirmDemoPayment(1L, "400")).willReturn(demoDto);

        mockMvc.perform(post("/api/payments/demo/confirm")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"paymentDbId\":\"400\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("DEMO_PAID"));
    }

    // ── GET /api/payments/{id} ────────────────────────────────────────────────

    @Test @DisplayName("GET /api/payments/300 → 200 for owner")
    void getPayment() throws Exception {
        setUserPrincipal();
        given(paymentService.getPayment(300L, 1L, "USER")).willReturn(samplePaymentDto);

        mockMvc.perform(get("/api/payments/300"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data._id").value("300"));
    }

    @Test @DisplayName("GET /api/payments/300 → 403 for unrelated user")
    void getPaymentUnauthorized() throws Exception {
        setUserPrincipal();
        given(paymentService.getPayment(300L, 1L, "USER"))
                .willThrow(ApiException.forbidden("Access denied"));

        mockMvc.perform(get("/api/payments/300"))
                .andExpect(status().isForbidden());
    }

    // ── Helpers ───────────────────────────────────────────────────────────────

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
}
