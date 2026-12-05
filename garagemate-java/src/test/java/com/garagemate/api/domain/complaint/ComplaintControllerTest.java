package com.garagemate.api.domain.complaint;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.garagemate.api.config.TestSecurityConfig;
import com.garagemate.api.domain.complaint.dto.ComplaintDto;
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

import java.util.List;

import static org.mockito.ArgumentMatchers.*;
import static org.mockito.BDDMockito.given;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@WebMvcTest(
    controllers = ComplaintController.class,
    excludeFilters = @ComponentScan.Filter(
        type = FilterType.ASSIGNABLE_TYPE,
        classes = JwtAuthenticationFilter.class
    )
)
@Import(TestSecurityConfig.class)
@DisplayName("ComplaintController (web layer)")
class ComplaintControllerTest {

    @Autowired MockMvc mockMvc;
    @Autowired ObjectMapper objectMapper;
    @MockBean  ComplaintService complaintService;

    private ComplaintDto sampleDto;

    private static final String VALID_BODY = """
            {"requestId":100,"category":"SERVICE_QUALITY",
             "description":"The mechanic arrived late and did poor work"}
            """;

    @BeforeEach
    void setUp() {
        sampleDto = ComplaintDto.builder()
                ._id("500")
                .category("SERVICE_QUALITY")
                .description("The mechanic arrived late and did poor work")
                .status(ComplaintStatus.OPEN)
                .build();
    }

    // ── POST /api/complaints ──────────────────────────────────────────────────

    @Test @DisplayName("POST /api/complaints → 201 for USER")
    void createComplaint() throws Exception {
        setUserPrincipal();
        given(complaintService.createComplaint(eq(1L), any())).willReturn(sampleDto);

        mockMvc.perform(post("/api/complaints")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(VALID_BODY))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data._id").value("500"))
                .andExpect(jsonPath("$.data.status").value("OPEN"))
                .andExpect(jsonPath("$.data.category").value("SERVICE_QUALITY"));
    }

    @Test @DisplayName("POST /api/complaints → 403 for GARAGE_OWNER")
    void createComplaintForbiddenForOwner() throws Exception {
        setOwnerPrincipal();

        mockMvc.perform(post("/api/complaints")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(VALID_BODY))
                .andExpect(status().isForbidden());
    }

    @Test @DisplayName("POST /api/complaints → 422 when requestId missing")
    void createComplaintMissingRequestId() throws Exception {
        setUserPrincipal();
        mockMvc.perform(post("/api/complaints")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"category\":\"SERVICE_QUALITY\"," +
                                 "\"description\":\"Bad service\"}"))
                .andExpect(status().isUnprocessableEntity());
    }

    @Test @DisplayName("POST /api/complaints → 422 when category blank")
    void createComplaintBlankCategory() throws Exception {
        setUserPrincipal();
        mockMvc.perform(post("/api/complaints")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"requestId\":100,\"category\":\"\"," +
                                 "\"description\":\"Bad service\"}"))
                .andExpect(status().isUnprocessableEntity());
    }

    @Test @DisplayName("POST /api/complaints → 422 when description blank")
    void createComplaintBlankDescription() throws Exception {
        setUserPrincipal();
        mockMvc.perform(post("/api/complaints")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"requestId\":100,\"category\":\"SERVICE_QUALITY\"," +
                                 "\"description\":\"\"}"))
                .andExpect(status().isUnprocessableEntity());
    }

    @Test @DisplayName("POST /api/complaints → 404 when request not found")
    void createComplaintRequestNotFound() throws Exception {
        setUserPrincipal();
        given(complaintService.createComplaint(eq(1L), any()))
                .willThrow(ApiException.notFound("Request not found"));

        mockMvc.perform(post("/api/complaints")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(VALID_BODY))
                .andExpect(status().isNotFound());
    }

    @Test @DisplayName("POST /api/complaints → 403 when unauthenticated")
    void createComplaintUnauthenticated() throws Exception {
        SecurityContextHolder.clearContext();

        mockMvc.perform(post("/api/complaints")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(VALID_BODY))
                .andExpect(status().isForbidden());
    }

    // ── GET /api/complaints/my ────────────────────────────────────────────────

    @Test @DisplayName("GET /api/complaints/my → 200 for USER")
    void getMyComplaints() throws Exception {
        setUserPrincipal();
        given(complaintService.getMyComplaints(1L)).willReturn(List.of(sampleDto));

        mockMvc.perform(get("/api/complaints/my"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0]._id").value("500"))
                .andExpect(jsonPath("$.data[0].status").value("OPEN"));
    }

    @Test @DisplayName("GET /api/complaints/my → 200 empty list")
    void getMyComplaintsEmpty() throws Exception {
        setUserPrincipal();
        given(complaintService.getMyComplaints(1L)).willReturn(List.of());

        mockMvc.perform(get("/api/complaints/my"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data").isArray())
                .andExpect(jsonPath("$.data").isEmpty());
    }

    @Test @DisplayName("GET /api/complaints/my → 403 for GARAGE_OWNER")
    void getMyComplaintsForbiddenForOwner() throws Exception {
        setOwnerPrincipal();

        mockMvc.perform(get("/api/complaints/my"))
                .andExpect(status().isForbidden());
    }

    // ── GET /api/complaints/:id ───────────────────────────────────────────────

    @Test @DisplayName("GET /api/complaints/500 → 200 for complaint owner")
    void getComplaint() throws Exception {
        setUserPrincipal();
        given(complaintService.getComplaint(500L, 1L, UserRole.USER)).willReturn(sampleDto);

        mockMvc.perform(get("/api/complaints/500"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data._id").value("500"));
    }

    @Test @DisplayName("GET /api/complaints/500 → 200 for ADMIN")
    void getComplaintAdmin() throws Exception {
        setAdminPrincipal();
        given(complaintService.getComplaint(500L, 99L, UserRole.ADMIN)).willReturn(sampleDto);

        mockMvc.perform(get("/api/complaints/500"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data._id").value("500"));
    }

    @Test @DisplayName("GET /api/complaints/500 → 403 for unrelated user")
    void getComplaintForbiddenForUnrelated() throws Exception {
        setUserPrincipal();
        given(complaintService.getComplaint(500L, 1L, UserRole.USER))
                .willThrow(ApiException.forbidden("Access denied"));

        mockMvc.perform(get("/api/complaints/500"))
                .andExpect(status().isForbidden());
    }

    @Test @DisplayName("GET /api/complaints/999 → 404 when not found")
    void getComplaintNotFound() throws Exception {
        setUserPrincipal();
        given(complaintService.getComplaint(999L, 1L, UserRole.USER))
                .willThrow(ApiException.notFound("Complaint not found"));

        mockMvc.perform(get("/api/complaints/999"))
                .andExpect(status().isNotFound());
    }

    @Test @DisplayName("GET /api/complaints/500 → 403 when unauthenticated")
    void getComplaintUnauthenticated() throws Exception {
        SecurityContextHolder.clearContext();

        mockMvc.perform(get("/api/complaints/500"))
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

    private void setAdminPrincipal() {
        UserPrincipal p = UserPrincipal.builder()
                .userId(99L).email("admin@test.com").role(UserRole.ADMIN).build();
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(p, null,
                        List.of(new SimpleGrantedAuthority("ROLE_ADMIN"))));
    }
}
