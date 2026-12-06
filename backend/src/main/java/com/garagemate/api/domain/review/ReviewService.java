package com.garagemate.api.domain.review;

import com.garagemate.api.domain.garage.Garage;
import com.garagemate.api.domain.garage.GarageRepository;
import com.garagemate.api.domain.notification.NotificationService;
import com.garagemate.api.domain.notification.NotificationType;
import com.garagemate.api.domain.request.AssistanceRequest;
import com.garagemate.api.domain.request.AssistanceRequestRepository;
import com.garagemate.api.domain.request.RequestStatus;
import com.garagemate.api.domain.review.dto.CreateReviewRequest;
import com.garagemate.api.domain.review.dto.RespondToReviewRequest;
import com.garagemate.api.domain.review.dto.ReviewDto;
import com.garagemate.api.domain.user.User;
import com.garagemate.api.domain.user.UserRepository;
import com.garagemate.api.domain.user.UserRole;
import com.garagemate.api.exception.ApiException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.List;

/**
 * ReviewService — mirrors Node.js reviewController.ts exactly.
 *
 * Rules:
 *  - Request must be PAID or CLOSED before a review is allowed.
 *  - Request must have a garage assigned.
 *  - One review per request (requestId has unique constraint).
 *  - Garage average rating and reviewCount are recalculated on create/delete
 *    using only non-hidden reviews.
 *  - Garage owner responds via POST /:id/respond.
 *  - User deletes own review via DELETE /:id.
 *  - Public GET /garage/:garageId shows non-hidden reviews only.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ReviewService {

    private final ReviewRepository            reviewRepository;
    private final AssistanceRequestRepository requestRepository;
    private final GarageRepository            garageRepository;
    private final UserRepository              userRepository;
    private final NotificationService         notificationService;

    // ── POST /api/reviews ────────────────────────────────────────────────────

    @Transactional
    public ReviewDto createReview(Long userId, CreateReviewRequest req) {
        // Find request owned by this user
        AssistanceRequest request = requestRepository
                .findByIdAndUserId(req.requestId(), userId)
                .orElseThrow(() -> ApiException.notFound("Request not found"));

        // Eligibility: PAID or CLOSED only
        if (request.getStatus() != RequestStatus.PAID
                && request.getStatus() != RequestStatus.CLOSED) {
            throw ApiException.badRequest("Can only review completed and paid services");
        }

        // Must have a garage
        if (request.getGarage() == null) {
            throw ApiException.badRequest("No garage assigned to this request");
        }

        // Duplicate prevention — unique constraint on request_id
        if (reviewRepository.existsByRequestId(req.requestId())) {
            throw ApiException.badRequest("You have already reviewed this service");
        }

        User user = userRepository.findById(userId).orElseThrow();
        Garage garage = request.getGarage();

        Review review = Review.builder()
                .user(user)
                .garage(garage)
                .request(request)
                .rating(req.rating())
                .reviewMessage(req.reviewMessage())
                .serviceQuality(req.serviceQuality())
                .responseTime(req.responseTime())
                .priceFairness(req.priceFairness())
                .build();

        Review saved = reviewRepository.save(review);

        // Recalculate garage rating (non-hidden reviews only)
        recalculateGarageRating(garage);

        // Notify garage owner
        Long garageOwnerId = garage.getOwner() != null ? garage.getOwner().getId() : null;
        if (garageOwnerId != null) {
            notificationService.createNotification(
                    garageOwnerId, UserRole.GARAGE_OWNER,
                    NotificationType.REVIEW_RECEIVED,
                    "New Review Received",
                    "You received a " + req.rating() + "-star review",
                    "/garage/reviews");
        }

        log.info("Review created id={} garageId={} rating={}", saved.getId(),
                garage.getId(), req.rating());
        return ReviewDto.from(saved);
    }

    // ── GET /api/reviews/garage/:garageId ────────────────────────────────────

    @Transactional(readOnly = true)
    public List<ReviewDto> getGarageReviews(Long garageId) {
        return reviewRepository
                .findByGarageIdAndIsHiddenFalseOrderByCreatedAtDesc(garageId)
                .stream().map(ReviewDto::fromWithUser).toList();
    }

    // ── GET /api/reviews/my ──────────────────────────────────────────────────

    @Transactional(readOnly = true)
    public List<ReviewDto> getMyReviews(Long userId) {
        return reviewRepository
                .findByUserIdOrderByCreatedAtDesc(userId)
                .stream().map(ReviewDto::fromWithGarage).toList();
    }

    // ── POST /api/reviews/:id/respond ────────────────────────────────────────

    @Transactional
    public ReviewDto respondToReview(Long ownerId, Long reviewId, RespondToReviewRequest req) {
        Garage garage = garageRepository.findByOwnerId(ownerId)
                .orElseThrow(() -> ApiException.notFound("Garage not found"));

        Review review = reviewRepository.findByIdAndGarageId(reviewId, garage.getId())
                .orElseThrow(() -> ApiException.notFound("Review not found"));

        review.setGarageResponse(req.response());
        review.setGarageResponseAt(LocalDateTime.now());
        reviewRepository.save(review);

        log.info("Garage {} responded to review {}", garage.getId(), reviewId);
        return ReviewDto.from(review);
    }

    // ── DELETE /api/reviews/:id ──────────────────────────────────────────────

    @Transactional
    public void deleteReview(Long userId, Long reviewId) {
        Review review = reviewRepository.findByIdAndUserId(reviewId, userId)
                .orElseThrow(() -> ApiException.notFound("Review not found"));

        Garage garage = review.getGarage();
        reviewRepository.delete(review);

        // Recalculate garage rating after deletion
        if (garage != null) {
            recalculateGarageRating(garage);
        }

        log.info("Review {} deleted by userId={}", reviewId, userId);
    }

    // ── Helpers ───────────────────────────────────────────────────────────────

    /**
     * Public entry point for external callers (e.g. AdminService after hide/unhide).
     * Delegates to the private recalculation method.
     */
    @Transactional
    public void recalculateGarageRatingPublic(Garage garage) {
        recalculateGarageRating(garage);
    }

    /**
     * Recalculates and persists garage.rating (avg of non-hidden reviews, 1 dp)
     * and garage.reviewCount. Mirrors original Node.js logic exactly.
     */
    private void recalculateGarageRating(Garage garage) {
        List<Review> visible = reviewRepository.findVisibleByGarageId(garage.getId());
        if (visible.isEmpty()) {
            garage.setRating(BigDecimal.ZERO);
            garage.setReviewCount(0);
        } else {
            double avg = visible.stream()
                    .mapToInt(Review::getRating)
                    .average()
                    .orElse(0.0);
            garage.setRating(
                    BigDecimal.valueOf(avg).setScale(1, RoundingMode.HALF_UP));
            garage.setReviewCount(visible.size());
        }
        garageRepository.save(garage);
    }
}
