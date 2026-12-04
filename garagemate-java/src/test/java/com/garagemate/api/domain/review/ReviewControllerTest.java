package com.garagemate.api.domain.review;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.garagemate.api.config.TestSecurityConfig;
import com.garagemate.api.domain.review.dto.ReviewDto;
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
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doThrow;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@WebMvcTest(
    controllers = ReviewController.class,
    excludeFilters = @ComponentScan.Filter(
        type = FilterType.ASSIGNABLE_TYPE,
        classes = JwtAuthenticationFilter.class
    )
)
@Import(TestSecurityConfig.class)
@DisplayName("ReviewController (web layer)")
class ReviewControllerTest {

    @Autowired MockMvc mockMvc;
    @Autowired ObjectMapper objectMapper;
    @MockBean  ReviewService reviewService;

    private ReviewDto sampleDto;

    private static final String VALID_BODY = """
            {"requestId":100,"rating":4,"reviewMessage":"Great!",
             "serviceQuality":4,"responseTime":5,"priceFairness":4}
            """;

    @BeforeEach
    void setUp() {
        sampleDto = ReviewDto.builder()
                ._id("500")
                .rating(4)
                .serviceQuality(4)
                .responseTime(5)
                .priceFairness(4)
                .reviewMessage("Great service!")
                .build();
    }

    // ── GET /api/reviews/garage/:garageId (public) ───────────────────────────

    @Test @DisplayName("GET /api/reviews/garage/20 → 200 without auth")
    void getGarageReviewsPublic() throws Exception {
        SecurityContextHolder.clearContext();
        given(reviewService.getGarageReviews(20L)).willReturn(List.of(sampleDto));

        mockMvc.perform(get("/api/reviews/garage/20"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0]._id").value("500"))
                .andExpect(jsonPath("$.data[0].rating").value(4));
    }

    @Test @DisplayName("GET /api/reviews/garage/20 → empty list")
    void getGarageReviewsEmpty() throws Exception {
        SecurityContextHolder.clearContext();
        given(reviewService.getGarageReviews(20L)).willReturn(List.of());

        mockMvc.perform(get("/api/reviews/garage/20"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data").isArray())
                .andExpect(jsonPath("$.data").isEmpty());
    }

    // ── GET /api/reviews/my ──────────────────────────────────────────────────

    @Test @DisplayName("GET /api/reviews/my → 200 for USER")
    void getMyReviews() throws Exception {
        setUserPrincipal();
        given(reviewService.getMyReviews(1L)).willReturn(List.of(sampleDto));

        mockMvc.perform(get("/api/reviews/my"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0]._id").value("500"));
    }

    @Test @DisplayName("GET /api/reviews/my → 403 for GARAGE_OWNER")
    void getMyReviewsForbiddenForOwner() throws Exception {
        setOwnerPrincipal();

        mockMvc.perform(get("/api/reviews/my"))
                .andExpect(status().isForbidden());
    }

    // ── POST /api/reviews ────────────────────────────────────────────────────

    @Test @DisplayName("POST /api/reviews → 201 for USER")
    void createReview() throws Exception {
        setUserPrincipal();
        given(reviewService.createReview(eq(1L), any())).willReturn(sampleDto);

        mockMvc.perform(post("/api/reviews")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(VALID_BODY))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data._id").value("500"))
                .andExpect(jsonPath("$.data.rating").value(4));
    }

    @Test @DisplayName("POST /api/reviews → 403 for GARAGE_OWNER")
    void createReviewForbiddenForOwner() throws Exception {
        setOwnerPrincipal();

        mockMvc.perform(post("/api/reviews")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(VALID_BODY))
                .andExpect(status().isForbidden());
    }

    @Test @DisplayName("POST /api/reviews → 422 when rating missing")
    void createReviewMissingRating() throws Exception {
        setUserPrincipal();
        mockMvc.perform(post("/api/reviews")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                            {"requestId":100,"serviceQuality":4,
                             "responseTime":5,"priceFairness":4}
                            """))
                .andExpect(status().isUnprocessableEntity());
    }

    @Test @DisplayName("POST /api/reviews → 422 when rating out of range")
    void createReviewRatingOutOfRange() throws Exception {
        setUserPrincipal();
        mockMvc.perform(post("/api/reviews")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                            {"requestId":100,"rating":6,"serviceQuality":4,
                             "responseTime":5,"priceFairness":4}
                            """))
                .andExpect(status().isUnprocessableEntity());
    }

    @Test @DisplayName("POST /api/reviews → 400 when duplicate review")
    void createReviewDuplicate() throws Exception {
        setUserPrincipal();
        given(reviewService.createReview(eq(1L), any()))
                .willThrow(ApiException.badRequest("You have already reviewed this service"));

        mockMvc.perform(post("/api/reviews")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(VALID_BODY))
                .andExpect(status().isBadRequest());
    }

    @Test @DisplayName("POST /api/reviews → 400 when request not eligible")
    void createReviewNotEligible() throws Exception {
        setUserPrincipal();
        given(reviewService.createReview(eq(1L), any()))
                .willThrow(ApiException.badRequest("Can only review completed and paid services"));

        mockMvc.perform(post("/api/reviews")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(VALID_BODY))
                .andExpect(status().isBadRequest());
    }

    @Test @DisplayName("POST /api/reviews → 404 when request not found")
    void createReviewRequestNotFound() throws Exception {
        setUserPrincipal();
        given(reviewService.createReview(eq(1L), any()))
                .willThrow(ApiException.notFound("Request not found"));

        mockMvc.perform(post("/api/reviews")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(VALID_BODY))
                .andExpect(status().isNotFound());
    }

    // ── POST /api/reviews/:id/respond ────────────────────────────────────────

    @Test @DisplayName("POST /api/reviews/500/respond → 200 for GARAGE_OWNER")
    void respondToReview() throws Exception {
        setOwnerPrincipal();
        ReviewDto respondedDto = ReviewDto.builder()
                ._id("500").rating(4).garageResponse("Thank you!").build();
        given(reviewService.respondToReview(eq(2L), eq(500L), any()))
                .willReturn(respondedDto);

        mockMvc.perform(post("/api/reviews/500/respond")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"response\":\"Thank you for your feedback!\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.garageResponse").value("Thank you!"));
    }

    @Test @DisplayName("POST /api/reviews/500/respond → 403 for USER")
    void respondToReviewForbiddenForUser() throws Exception {
        setUserPrincipal();

        mockMvc.perform(post("/api/reviews/500/respond")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"response\":\"Thanks!\"}"))
                .andExpect(status().isForbidden());
    }

    @Test @DisplayName("POST /api/reviews/500/respond → 422 when response blank")
    void respondToReviewBlankBody() throws Exception {
        setOwnerPrincipal();
        mockMvc.perform(post("/api/reviews/500/respond")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"response\":\"\"}"))
                .andExpect(status().isUnprocessableEntity());
    }

    @Test @DisplayName("POST /api/reviews/999/respond → 404 when review not found")
    void respondToReviewNotFound() throws Exception {
        setOwnerPrincipal();
        given(reviewService.respondToReview(eq(2L), eq(999L), any()))
                .willThrow(ApiException.notFound("Review not found"));

        mockMvc.perform(post("/api/reviews/999/respond")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"response\":\"Thanks!\"}"))
                .andExpect(status().isNotFound());
    }

    // ── DELETE /api/reviews/:id ──────────────────────────────────────────────

    @Test @DisplayName("DELETE /api/reviews/500 → 200 for owner")
    void deleteReview() throws Exception {
        setUserPrincipal();
        doNothing().when(reviewService).deleteReview(1L, 500L);

        mockMvc.perform(delete("/api/reviews/500"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true));
    }

    @Test @DisplayName("DELETE /api/reviews/500 → 403 for GARAGE_OWNER")
    void deleteReviewForbiddenForOwner() throws Exception {
        setOwnerPrincipal();

        mockMvc.perform(delete("/api/reviews/500"))
                .andExpect(status().isForbidden());
    }

    @Test @DisplayName("DELETE /api/reviews/999 → 404 when not found")
    void deleteReviewNotFound() throws Exception {
        setUserPrincipal();
        doThrow(ApiException.notFound("Review not found"))
                .when(reviewService).deleteReview(1L, 999L);

        mockMvc.perform(delete("/api/reviews/999"))
                .andExpect(status().isNotFound());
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
