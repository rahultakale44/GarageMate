package com.garagemate.api.admin;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.garagemate.api.admin.dto.*;
import com.garagemate.api.config.TestSecurityConfig;
import com.garagemate.api.domain.complaint.ComplaintStatus;
import com.garagemate.api.domain.complaint.dto.ComplaintDto;
import com.garagemate.api.domain.garage.dto.GarageDto;
import com.garagemate.api.domain.review.dto.ReviewDto;
import com.garagemate.api.domain.user.UserRole;
import com.garagemate.api.domain.user.dto.UserDto;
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

import java.util.List;

import static org.mockito.ArgumentMatchers.*;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.doNothing;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@WebMvcTest(
    controllers = AdminController.class,
    excludeFilters = @ComponentScan.Filter(
        type = FilterType.ASSIGNABLE_TYPE,
        classes = JwtAuthenticationFilter.class
    )
)
@Import(TestSecurityConfig.class)
@DisplayName("AdminController (web layer)")
class AdminControllerTest {

    @Autowired MockMvc mockMvc;
    @Autowired ObjectMapper objectMapper;
    @MockBean  AdminService adminService;

    // ── Setup ─────────────────────────────────────────────────────────────────

    @BeforeEach
    void setAdminPrincipal() {
        UserPrincipal p = UserPrincipal.builder()
                .userId(99L).email("admin@test.com").role(UserRole.ADMIN).build();
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(p, null,
                        List.of(new SimpleGrantedAuthority("ROLE_ADMIN"))));
    }

    // ── Authorization ─────────────────────────────────────────────────────────

    @Test @DisplayName("GET /api/admin/dashboard → 403 for USER")
    void dashboardForbiddenForUser() throws Exception {
        UserPrincipal p = UserPrincipal.builder()
                .userId(1L).email("user@test.com").role(UserRole.USER).build();
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(p, null,
                        List.of(new SimpleGrantedAuthority("ROLE_USER"))));

        mockMvc.perform(get("/api/admin/dashboard"))
                .andExpect(status().isForbidden());
    }

    @Test @DisplayName("GET /api/admin/dashboard → 403 for GARAGE_OWNER")
    void dashboardForbiddenForGarageOwner() throws Exception {
        UserPrincipal p = UserPrincipal.builder()
                .userId(2L).email("owner@test.com").role(UserRole.GARAGE_OWNER).build();
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(p, null,
                        List.of(new SimpleGrantedAuthority("ROLE_GARAGE_OWNER"))));

        mockMvc.perform(get("/api/admin/dashboard"))
                .andExpect(status().isForbidden());
    }

    // ── Dashboard ─────────────────────────────────────────────────────────────

    @Test @DisplayName("GET /api/admin/dashboard → 200 for ADMIN")
    void getDashboard() throws Exception {
        DashboardStatsDto stats = DashboardStatsDto.builder()
                .totalUsers(50L).totalGarageOwners(10L).totalGarages(10L)
                .verifiedGarages(8L).pendingVerifications(2L)
                .activeRequests(40L).completedRequests(60L).totalRequests(100L)
                .totalRevenue(9800.0).pendingComplaints(5L)
                .verificationStats(DashboardStatsDto.VerificationStatsDto.builder()
                        .approved(8L).pending(2L).rejected(0L).underReview(1L).build())
                .build();
        given(adminService.getDashboardStats()).willReturn(stats);

        mockMvc.perform(get("/api/admin/dashboard"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalUsers").value(50))
                .andExpect(jsonPath("$.data.totalGarages").value(10))
                .andExpect(jsonPath("$.data.pendingVerifications").value(2));
    }

    // ── Users ─────────────────────────────────────────────────────────────────

    @Test @DisplayName("GET /api/admin/users → 200 with pagination")
    void getUsers() throws Exception {
        AdminPageResponse<UserDto> response = AdminPageResponse.of(List.of(), 0L, 1, 20);
        given(adminService.getUsers(null, 1, 20)).willReturn(response);

        mockMvc.perform(get("/api/admin/users"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.pagination.page").value(1));
    }

    @Test @DisplayName("GET /api/admin/garage-owners → 200")
    void getGarageOwners() throws Exception {
        AdminPageResponse<UserDto> response = AdminPageResponse.of(List.of(), 0L, 1, 20);
        given(adminService.getGarageOwners(null, 1, 20)).willReturn(response);

        mockMvc.perform(get("/api/admin/garage-owners"))
                .andExpect(status().isOk());
    }

    @Test @DisplayName("PATCH /api/admin/users/1/block → 200")
    void blockUser() throws Exception {
        UserDto blocked = UserDto.builder().id("1").name("Alice").email("a@t.com")
                .role(UserRole.USER).isBlocked(true).build();
        given(adminService.blockUser(1L)).willReturn(blocked);

        mockMvc.perform(patch("/api/admin/users/1/block"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value("1"));
    }

    @Test @DisplayName("PATCH /api/admin/users/999/block → 404")
    void blockUserNotFound() throws Exception {
        given(adminService.blockUser(999L))
                .willThrow(ApiException.notFound("User not found"));

        mockMvc.perform(patch("/api/admin/users/999/block"))
                .andExpect(status().isNotFound());
    }

    // ── Garage verification ───────────────────────────────────────────────────

    @Test @DisplayName("GET /api/admin/verifications → 200")
    void getVerificationQueue() throws Exception {
        given(adminService.getVerificationQueue(null)).willReturn(List.of());

        mockMvc.perform(get("/api/admin/verifications"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data").isArray());
    }

    @Test @DisplayName("PATCH /api/admin/garages/20/approve → 200")
    void approveGarage() throws Exception {
        GarageDto dto = GarageDto.builder()._id("20").name("Quick Fix").build();
        given(adminService.approveGarage(20L, 99L)).willReturn(dto);

        mockMvc.perform(patch("/api/admin/garages/20/approve"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data._id").value("20"));
    }

    @Test @DisplayName("PATCH /api/admin/garages/20/reject → 200")
    void rejectGarage() throws Exception {
        doNothing().when(adminService).rejectGarage(eq(20L), any(), eq(99L));

        mockMvc.perform(patch("/api/admin/garages/20/reject")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"Missing documents\"}"))
                .andExpect(status().isOk());
    }

    @Test @DisplayName("PATCH /api/admin/garages/20/suspend → 200")
    void suspendGarage() throws Exception {
        doNothing().when(adminService).suspendGarage(eq(20L), any(), eq(99L));

        mockMvc.perform(patch("/api/admin/garages/20/suspend")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"Policy violation\"}"))
                .andExpect(status().isOk());
    }

    // ── Requests ──────────────────────────────────────────────────────────────

    @Test @DisplayName("GET /api/admin/requests → 200")
    void getAllRequests() throws Exception {
        AdminPageResponse<com.garagemate.api.domain.request.dto.RequestDto> response =
                AdminPageResponse.of(List.of(), 0L, 1, 20);
        given(adminService.getAllRequests(null, 1, 20)).willReturn(response);

        mockMvc.perform(get("/api/admin/requests"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.pagination.total").value(0));
    }

    // ── Payments ──────────────────────────────────────────────────────────────

    @Test @DisplayName("GET /api/admin/payments → 200")
    void getAllPayments() throws Exception {
        AdminPageResponse<com.garagemate.api.domain.payment.dto.PaymentDto> response =
                AdminPageResponse.of(List.of(), 0L, 1, 20);
        given(adminService.getAllPayments(1, 20)).willReturn(response);

        mockMvc.perform(get("/api/admin/payments"))
                .andExpect(status().isOk());
    }

    // ── Complaints ────────────────────────────────────────────────────────────

    @Test @DisplayName("GET /api/admin/complaints → 200")
    void getAllComplaints() throws Exception {
        ComplaintDto dto = ComplaintDto.builder()._id("500")
                .category("SERVICE_QUALITY").status(ComplaintStatus.OPEN).build();
        given(adminService.getAllComplaints(null)).willReturn(List.of(dto));

        mockMvc.perform(get("/api/admin/complaints"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0]._id").value("500"));
    }

    @Test @DisplayName("PATCH /api/admin/complaints/500/resolve → 200")
    void resolveComplaint() throws Exception {
        ComplaintDto resolved = ComplaintDto.builder()._id("500")
                .status(ComplaintStatus.RESOLVED).resolution("Refund issued").build();
        given(adminService.resolveComplaint(eq(500L), eq(99L), any()))
                .willReturn(resolved);

        mockMvc.perform(patch("/api/admin/complaints/500/resolve")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"resolution\":\"Refund issued\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("RESOLVED"));
    }

    @Test @DisplayName("PATCH /api/admin/complaints/500/resolve → 422 when resolution missing")
    void resolveComplaintMissingResolution() throws Exception {
        mockMvc.perform(patch("/api/admin/complaints/500/resolve")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"adminNotes\":\"Noted\"}"))
                .andExpect(status().isUnprocessableEntity());
    }

    // ── Reviews ───────────────────────────────────────────────────────────────

    @Test @DisplayName("PATCH /api/admin/reviews/300/hide → 200")
    void hideReview() throws Exception {
        ReviewDto hidden = ReviewDto.builder()._id("300").rating(4).isHidden(true).build();
        given(adminService.hideReview(300L)).willReturn(hidden);

        mockMvc.perform(patch("/api/admin/reviews/300/hide"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data._id").value("300"));
    }

    @Test @DisplayName("PATCH /api/admin/reviews/999/hide → 404")
    void hideReviewNotFound() throws Exception {
        given(adminService.hideReview(999L))
                .willThrow(ApiException.notFound("Review not found"));

        mockMvc.perform(patch("/api/admin/reviews/999/hide"))
                .andExpect(status().isNotFound());
    }
}
