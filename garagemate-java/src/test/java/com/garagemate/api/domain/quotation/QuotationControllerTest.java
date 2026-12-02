package com.garagemate.api.domain.quotation;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.garagemate.api.config.TestSecurityConfig;
import com.garagemate.api.domain.quotation.dto.QuotationDto;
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
    controllers = QuotationController.class,
    excludeFilters = @ComponentScan.Filter(
        type = FilterType.ASSIGNABLE_TYPE,
        classes = JwtAuthenticationFilter.class
    )
)
@Import(TestSecurityConfig.class)
@DisplayName("QuotationController (web layer)")
class QuotationControllerTest {

    @Autowired MockMvc mockMvc;
    @Autowired ObjectMapper objectMapper;
    @MockBean  QuotationService quotationService;

    private QuotationDto sampleDto;

    private static final String CREATE_BODY = """
            {
              "requestId": "100",
              "inspectionNotes": "Full engine inspection completed — valves worn",
              "labourCharge": 1500.00,
              "visitingCharge": 99.00,
              "parts": [{"name":"Valve Kit","quantity":2,"price":200.00}],
              "tax": 100.00,
              "discount": 0,
              "estimatedRepairTime": "4 hours",
              "terms": "Standard warranty"
            }
            """;

    @BeforeEach
    void setUp() {
        sampleDto = QuotationDto.builder()
                ._id("500")
                .requestId("100")
                .garageId("20")
                .userId("1")
                .status(QuotationStatus.DRAFT)
                .labourCharge(new BigDecimal("1500.00"))
                .visitingCharge(new BigDecimal("99.00"))
                .tax(new BigDecimal("100.00"))
                .discount(BigDecimal.ZERO)
                .totalAmount(new BigDecimal("2099.00"))
                .estimatedRepairTime("4 hours")
                .validUntil(LocalDateTime.now().plusHours(24))
                .inspectionNotes("Full engine inspection completed — valves worn")
                .parts(List.of())
                .build();
    }

    // ── POST /api/quotations ───────────────────────────────────────────────────

    @Test @DisplayName("POST /api/quotations → 201 for GARAGE_OWNER")
    void createQuotation() throws Exception {
        setOwnerPrincipal();
        given(quotationService.createQuotation(eq(2L), any())).willReturn(sampleDto);

        mockMvc.perform(post("/api/quotations")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(CREATE_BODY))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data._id").value("500"))
                .andExpect(jsonPath("$.data.totalAmount").value(2099.00))
                .andExpect(jsonPath("$.data.status").value("DRAFT"));
    }

    @Test @DisplayName("POST /api/quotations → 403 for USER role")
    void createQuotationForbiddenForUser() throws Exception {
        setUserPrincipal();

        mockMvc.perform(post("/api/quotations")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(CREATE_BODY))
                .andExpect(status().isForbidden());
    }

    @Test @DisplayName("POST /api/quotations → 422 when inspectionNotes too short")
    void createQuotationValidationFails() throws Exception {
        setOwnerPrincipal();
        String badBody = """
                {
                  "requestId":"100",
                  "inspectionNotes":"short",
                  "labourCharge":1500.00,
                  "visitingCharge":99.00,
                  "estimatedRepairTime":"4 hours"
                }
                """;

        mockMvc.perform(post("/api/quotations")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(badBody))
                .andExpect(status().isUnprocessableEntity());
    }

    @Test @DisplayName("POST /api/quotations → 422 when requestId missing")
    void createQuotationMissingRequestId() throws Exception {
        setOwnerPrincipal();
        String badBody = """
                {
                  "inspectionNotes":"Full engine inspection completed — valves worn",
                  "labourCharge":1500.00,
                  "visitingCharge":99.00,
                  "estimatedRepairTime":"4 hours"
                }
                """;

        mockMvc.perform(post("/api/quotations")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(badBody))
                .andExpect(status().isUnprocessableEntity());
    }

    // ── POST /api/quotations/{id}/send ────────────────────────────────────────

    @Test @DisplayName("POST /api/quotations/500/send → 200 for GARAGE_OWNER")
    void sendQuotation() throws Exception {
        setOwnerPrincipal();
        QuotationDto sentDto = QuotationDto.builder()
                ._id("500").status(QuotationStatus.SENT)
                .totalAmount(new BigDecimal("2099.00")).build();
        given(quotationService.sendQuotation(2L, 500L)).willReturn(sentDto);

        mockMvc.perform(post("/api/quotations/500/send"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data._id").value("500"))
                .andExpect(jsonPath("$.data.status").value("SENT"));
    }

    @Test @DisplayName("POST /api/quotations/500/send → 403 for USER role")
    void sendQuotationForbiddenForUser() throws Exception {
        setUserPrincipal();

        mockMvc.perform(post("/api/quotations/500/send"))
                .andExpect(status().isForbidden());
    }

    @Test @DisplayName("POST /api/quotations/999/send → 404 when not found")
    void sendQuotationNotFound() throws Exception {
        setOwnerPrincipal();
        given(quotationService.sendQuotation(2L, 999L))
                .willThrow(ApiException.notFound("Quotation not found"));

        mockMvc.perform(post("/api/quotations/999/send"))
                .andExpect(status().isNotFound());
    }

    // ── PATCH /api/quotations/{id} ────────────────────────────────────────────

    @Test @DisplayName("PATCH /api/quotations/501 → 200 for GARAGE_OWNER")
    void updateQuotation() throws Exception {
        setOwnerPrincipal();
        QuotationDto updatedDto = QuotationDto.builder()
                ._id("501").status(QuotationStatus.DRAFT)
                .totalAmount(new BigDecimal("2649.00")).build();
        given(quotationService.updateQuotation(eq(2L), eq(501L), any())).willReturn(updatedDto);

        mockMvc.perform(patch("/api/quotations/501")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(CREATE_BODY))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data._id").value("501"))
                .andExpect(jsonPath("$.data.totalAmount").value(2649.00));
    }

    @Test @DisplayName("PATCH /api/quotations/500 → 400 when already SENT")
    void updateSentQuotation() throws Exception {
        setOwnerPrincipal();
        given(quotationService.updateQuotation(eq(2L), eq(500L), any()))
                .willThrow(ApiException.badRequest("Cannot update sent quotation"));

        mockMvc.perform(patch("/api/quotations/500")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(CREATE_BODY))
                .andExpect(status().isBadRequest());
    }

    // ── POST /api/quotations/{id}/approve ─────────────────────────────────────

    @Test @DisplayName("POST /api/quotations/500/approve → 200 for USER")
    void approveQuotation() throws Exception {
        setUserPrincipal();
        QuotationDto approvedDto = QuotationDto.builder()
                ._id("500").status(QuotationStatus.APPROVED)
                .approvedAt(LocalDateTime.now()).build();
        given(quotationService.approveQuotation(500L, 1L)).willReturn(approvedDto);

        mockMvc.perform(post("/api/quotations/500/approve"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("APPROVED"))
                .andExpect(jsonPath("$.data.approvedAt").isNotEmpty());
    }

    @Test @DisplayName("POST /api/quotations/500/approve → 403 for GARAGE_OWNER")
    void approveQuotationForbiddenForOwner() throws Exception {
        setOwnerPrincipal();

        mockMvc.perform(post("/api/quotations/500/approve"))
                .andExpect(status().isForbidden());
    }

    @Test @DisplayName("POST /api/quotations/500/approve → 400 when not SENT")
    void approveQuotationWrongStatus() throws Exception {
        setUserPrincipal();
        given(quotationService.approveQuotation(500L, 1L))
                .willThrow(ApiException.badRequest("Quotation cannot be approved"));

        mockMvc.perform(post("/api/quotations/500/approve"))
                .andExpect(status().isBadRequest());
    }

    @Test @DisplayName("POST /api/quotations/500/approve → 400 when expired")
    void approveExpiredQuotation() throws Exception {
        setUserPrincipal();
        given(quotationService.approveQuotation(500L, 1L))
                .willThrow(ApiException.badRequest("Quotation has expired"));

        mockMvc.perform(post("/api/quotations/500/approve"))
                .andExpect(status().isBadRequest());
    }

    // ── POST /api/quotations/{id}/reject ─────────────────────────────────────

    @Test @DisplayName("POST /api/quotations/500/reject → 200 for USER")
    void rejectQuotation() throws Exception {
        setUserPrincipal();
        QuotationDto rejectedDto = QuotationDto.builder()
                ._id("500").status(QuotationStatus.REJECTED)
                .rejectionReason("Price too high for the work described")
                .rejectedAt(LocalDateTime.now()).build();
        given(quotationService.rejectQuotation(eq(500L), eq(1L), any()))
                .willReturn(rejectedDto);

        mockMvc.perform(post("/api/quotations/500/reject")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"Price too high for the work described\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("REJECTED"))
                .andExpect(jsonPath("$.data.rejectionReason")
                        .value("Price too high for the work described"));
    }

    @Test @DisplayName("POST /api/quotations/500/reject → 422 when reason too short")
    void rejectValidationFails() throws Exception {
        setUserPrincipal();

        mockMvc.perform(post("/api/quotations/500/reject")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"Too short\"}"))
                .andExpect(status().isUnprocessableEntity());
    }

    @Test @DisplayName("POST /api/quotations/500/reject → 422 when reason missing")
    void rejectMissingReason() throws Exception {
        setUserPrincipal();

        mockMvc.perform(post("/api/quotations/500/reject")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isUnprocessableEntity());
    }

    @Test @DisplayName("POST /api/quotations/500/reject → 403 for GARAGE_OWNER")
    void rejectForbiddenForOwner() throws Exception {
        setOwnerPrincipal();

        mockMvc.perform(post("/api/quotations/500/reject")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"Price too high for the work described\"}"))
                .andExpect(status().isForbidden());
    }

    // ── GET /api/quotations/request/{requestId} ───────────────────────────────

    @Test @DisplayName("GET /api/quotations/request/100 → 200 for USER")
    void getQuotationByRequest() throws Exception {
        setUserPrincipal();
        given(quotationService.getQuotationByRequest(100L, 1L)).willReturn(sampleDto);

        mockMvc.perform(get("/api/quotations/request/100"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data._id").value("500"))
                .andExpect(jsonPath("$.data.requestId").value("100"));
    }

    @Test @DisplayName("GET /api/quotations/request/100 → 404 when not found")
    void getQuotationByRequestNotFound() throws Exception {
        setUserPrincipal();
        given(quotationService.getQuotationByRequest(999L, 1L))
                .willThrow(ApiException.notFound("Quotation not found"));

        mockMvc.perform(get("/api/quotations/request/999"))
                .andExpect(status().isNotFound());
    }

    @Test @DisplayName("GET /api/quotations/request/100 → 403 when no access")
    void getQuotationByRequestForbidden() throws Exception {
        setUserPrincipal();
        given(quotationService.getQuotationByRequest(100L, 1L))
                .willThrow(ApiException.forbidden("Access denied"));

        mockMvc.perform(get("/api/quotations/request/100"))
                .andExpect(status().isForbidden());
    }

    // ── GET /api/quotations/{id} ──────────────────────────────────────────────

    @Test @DisplayName("GET /api/quotations/500 → 200 for authenticated user")
    void getQuotation() throws Exception {
        setUserPrincipal();
        given(quotationService.getQuotation(500L, 1L, "USER")).willReturn(sampleDto);

        mockMvc.perform(get("/api/quotations/500"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data._id").value("500"));
    }

    @Test @DisplayName("GET /api/quotations/500 → 403 when unrelated user")
    void getQuotationForbidden() throws Exception {
        setUserPrincipal();
        given(quotationService.getQuotation(500L, 1L, "USER"))
                .willThrow(ApiException.forbidden("Access denied"));

        mockMvc.perform(get("/api/quotations/500"))
                .andExpect(status().isForbidden());
    }

    @Test @DisplayName("GET /api/quotations/999 → 404 when not found")
    void getQuotationNotFound() throws Exception {
        setUserPrincipal();
        given(quotationService.getQuotation(999L, 1L, "USER"))
                .willThrow(ApiException.notFound("Quotation not found"));

        mockMvc.perform(get("/api/quotations/999"))
                .andExpect(status().isNotFound());
    }

    // ── Unauthenticated ───────────────────────────────────────────────────────

    @Test @DisplayName("GET /api/quotations/500 → 401/403 when not authenticated")
    void unauthenticated() throws Exception {
        SecurityContextHolder.clearContext();

        mockMvc.perform(get("/api/quotations/500"))
                .andExpect(status().isForbidden());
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
}
