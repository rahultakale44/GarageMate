package com.garagemate.api.domain.review;

import com.garagemate.api.common.ApiResponse;
import com.garagemate.api.domain.review.dto.CreateReviewRequest;
import com.garagemate.api.domain.review.dto.RespondToReviewRequest;
import com.garagemate.api.domain.review.dto.ReviewDto;
import com.garagemate.api.security.UserPrincipal;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * Review endpoints — mirrors Node.js reviewRoutes.ts exactly.
 *
 * PUBLIC:
 *   GET  /api/reviews/garage/:garageId
 *
 * USER:
 *   POST   /api/reviews
 *   GET    /api/reviews/my
 *   DELETE /api/reviews/:id
 *
 * GARAGE_OWNER:
 *   POST /api/reviews/:id/respond
 *
 * Path ordering: /garage/:garageId and /my declared before /:id
 * to prevent literal segments matching as an ID.
 */
@RestController
@RequestMapping("/api/reviews")
@RequiredArgsConstructor
public class ReviewController {

    private final ReviewService reviewService;

    // ── GET /api/reviews/garage/:garageId (public) ───────────────────────────

    @GetMapping("/garage/{garageId}")
    public ResponseEntity<ApiResponse<List<ReviewDto>>> getGarageReviews(
            @PathVariable Long garageId) {

        List<ReviewDto> reviews = reviewService.getGarageReviews(garageId);
        return ResponseEntity.ok(ApiResponse.success(reviews));
    }

    // ── GET /api/reviews/my ──────────────────────────────────────────────────

    @GetMapping("/my")
    @PreAuthorize("hasRole('USER')")
    public ResponseEntity<ApiResponse<List<ReviewDto>>> getMyReviews(
            @AuthenticationPrincipal UserPrincipal principal) {

        List<ReviewDto> reviews = reviewService.getMyReviews(principal.getUserId());
        return ResponseEntity.ok(ApiResponse.success(reviews));
    }

    // ── POST /api/reviews ────────────────────────────────────────────────────

    @PostMapping
    @PreAuthorize("hasRole('USER')")
    public ResponseEntity<ApiResponse<ReviewDto>> createReview(
            @AuthenticationPrincipal UserPrincipal principal,
            @Valid @RequestBody CreateReviewRequest req) {

        ReviewDto dto = reviewService.createReview(principal.getUserId(), req);
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.success("Review submitted successfully", dto));
    }

    // ── POST /api/reviews/:id/respond ────────────────────────────────────────

    @PostMapping("/{id}/respond")
    @PreAuthorize("hasRole('GARAGE_OWNER')")
    public ResponseEntity<ApiResponse<ReviewDto>> respondToReview(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable Long id,
            @Valid @RequestBody RespondToReviewRequest req) {

        ReviewDto dto = reviewService.respondToReview(principal.getUserId(), id, req);
        return ResponseEntity.ok(ApiResponse.success("Response added successfully", dto));
    }

    // ── DELETE /api/reviews/:id ──────────────────────────────────────────────

    @DeleteMapping("/{id}")
    @PreAuthorize("hasRole('USER')")
    public ResponseEntity<ApiResponse<Void>> deleteReview(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable Long id) {

        reviewService.deleteReview(principal.getUserId(), id);
        return ResponseEntity.ok(ApiResponse.success("Review deleted successfully"));
    }
}
