package com.garagemate.api.domain.review;

import com.garagemate.api.domain.garage.Garage;
import com.garagemate.api.domain.garage.GarageRepository;
import com.garagemate.api.domain.garage.VerificationStatus;
import com.garagemate.api.domain.notification.NotificationService;
import com.garagemate.api.domain.request.AssistanceRequest;
import com.garagemate.api.domain.request.AssistanceRequestRepository;
import com.garagemate.api.domain.request.IssueCategory;
import com.garagemate.api.domain.request.RequestStatus;
import com.garagemate.api.domain.request.Urgency;
import com.garagemate.api.domain.review.dto.CreateReviewRequest;
import com.garagemate.api.domain.review.dto.RespondToReviewRequest;
import com.garagemate.api.domain.review.dto.ReviewDto;
import com.garagemate.api.domain.user.User;
import com.garagemate.api.domain.user.UserRepository;
import com.garagemate.api.domain.user.UserRole;
import com.garagemate.api.exception.ApiException;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
@DisplayName("ReviewService")
class ReviewServiceTest {

    @Mock private ReviewRepository            reviewRepository;
    @Mock private AssistanceRequestRepository requestRepository;
    @Mock private GarageRepository            garageRepository;
    @Mock private UserRepository              userRepository;
    @Mock private NotificationService         notificationService;

    @InjectMocks private ReviewService svc;

    private User user;
    private User garageOwner;
    private Garage garage;
    private AssistanceRequest paidRequest;
    private Review existingReview;

    @BeforeEach
    void setUp() {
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

        paidRequest = new AssistanceRequest();
        paidRequest.setId(100L);
        paidRequest.setUser(user);
        paidRequest.setGarage(garage);
        paidRequest.setIssueCategory(IssueCategory.TYRE_PUNCTURE);
        paidRequest.setIssueDescription("Flat tyre");
        paidRequest.setLatitude(new BigDecimal("12.9716"));
        paidRequest.setLongitude(new BigDecimal("77.5946"));
        paidRequest.setAddress("Test Location");
        paidRequest.setStatus(RequestStatus.PAID);
        paidRequest.setUrgency(Urgency.MEDIUM);
        paidRequest.setBookingFee(new BigDecimal("99.00"));
        paidRequest.setIssueImages(new ArrayList<>());
        paidRequest.setStatusHistory(new ArrayList<>());

        existingReview = Review.builder()
                .id(500L).user(user).garage(garage).request(paidRequest)
                .rating(4).serviceQuality(4).responseTime(5).priceFairness(4)
                .build();
    }

    private CreateReviewRequest validReq() {
        return new CreateReviewRequest(100L, 4, "Great service!", 4, 5, 4);
    }

    // ── createReview ─────────────────────────────────────────────────────────

    @Nested @DisplayName("createReview")
    class CreateReview {

        @Test @DisplayName("creates review and recalculates garage rating")
        void createsReviewAndUpdatesRating() {
            given(requestRepository.findByIdAndUserId(100L, 1L))
                    .willReturn(Optional.of(paidRequest));
            given(reviewRepository.existsByRequestId(100L)).willReturn(false);
            given(userRepository.findById(1L)).willReturn(Optional.of(user));
            given(reviewRepository.save(any())).willAnswer(inv -> {
                Review r = inv.getArgument(0);
                r.setId(500L);
                return r;
            });
            // After save, one visible review with rating 4
            Review r = existingReview;
            given(reviewRepository.findVisibleByGarageId(20L)).willReturn(List.of(r));
            given(garageRepository.save(any())).willReturn(garage);

            ReviewDto result = svc.createReview(1L, validReq());

            assertThat(result.get_id()).isEqualTo("500");
            assertThat(result.getRating()).isEqualTo(4);
            // Garage rating must be recalculated
            verify(garageRepository).save(argThat(g ->
                    g.getRating().compareTo(new BigDecimal("4.0")) == 0
                    && g.getReviewCount() == 1));
            // Notify garage owner
            verify(notificationService).createNotification(
                    eq(2L), eq(UserRole.GARAGE_OWNER), eq("REVIEW_RECEIVED"),
                    any(), any(), any());
        }

        @Test @DisplayName("CLOSED request is also eligible")
        void closedRequestEligible() {
            paidRequest.setStatus(RequestStatus.CLOSED);
            given(requestRepository.findByIdAndUserId(100L, 1L))
                    .willReturn(Optional.of(paidRequest));
            given(reviewRepository.existsByRequestId(100L)).willReturn(false);
            given(userRepository.findById(1L)).willReturn(Optional.of(user));
            given(reviewRepository.save(any())).willAnswer(inv -> {
                Review r = inv.getArgument(0);
                r.setId(501L);
                return r;
            });
            given(reviewRepository.findVisibleByGarageId(20L)).willReturn(List.of());
            given(garageRepository.save(any())).willReturn(garage);

            ReviewDto result = svc.createReview(1L, validReq());
            assertThat(result).isNotNull();
        }

        @Test @DisplayName("rejects when request not PAID or CLOSED")
        void rejectsIneligibleStatus() {
            paidRequest.setStatus(RequestStatus.SERVICE_COMPLETED);
            given(requestRepository.findByIdAndUserId(100L, 1L))
                    .willReturn(Optional.of(paidRequest));

            assertThatThrownBy(() -> svc.createReview(1L, validReq()))
                    .isInstanceOf(ApiException.class)
                    .hasMessageContaining("completed and paid");
        }

        @Test @DisplayName("rejects duplicate review for same request")
        void rejectsDuplicate() {
            given(requestRepository.findByIdAndUserId(100L, 1L))
                    .willReturn(Optional.of(paidRequest));
            given(reviewRepository.existsByRequestId(100L)).willReturn(true);

            assertThatThrownBy(() -> svc.createReview(1L, validReq()))
                    .isInstanceOf(ApiException.class)
                    .hasMessageContaining("already reviewed");
        }

        @Test @DisplayName("rejects when request has no garage assigned")
        void rejectsNoGarage() {
            paidRequest.setGarage(null);
            given(requestRepository.findByIdAndUserId(100L, 1L))
                    .willReturn(Optional.of(paidRequest));

            assertThatThrownBy(() -> svc.createReview(1L, validReq()))
                    .isInstanceOf(ApiException.class)
                    .hasMessageContaining("No garage assigned");
        }

        @Test @DisplayName("404 when request not found or not owned by user")
        void requestNotFound() {
            given(requestRepository.findByIdAndUserId(100L, 99L))
                    .willReturn(Optional.empty());

            assertThatThrownBy(() -> svc.createReview(99L, validReq()))
                    .isInstanceOf(ApiException.class)
                    .hasMessageContaining("Request not found");
        }

        @Test @DisplayName("garage rating reset to 0 when all reviews deleted then new one added")
        void garagRatingRecalculatedFromAllVisible() {
            given(requestRepository.findByIdAndUserId(100L, 1L))
                    .willReturn(Optional.of(paidRequest));
            given(reviewRepository.existsByRequestId(100L)).willReturn(false);
            given(userRepository.findById(1L)).willReturn(Optional.of(user));
            given(reviewRepository.save(any())).willAnswer(inv -> {
                Review r = inv.getArgument(0);
                r.setId(502L);
                return r;
            });
            // Three reviews: avg = (5+3+4)/3 = 4.0
            Review r1 = Review.builder().id(1L).rating(5).user(user).garage(garage)
                    .request(paidRequest).serviceQuality(5).responseTime(5).priceFairness(5).build();
            Review r2 = Review.builder().id(2L).rating(3).user(user).garage(garage)
                    .request(paidRequest).serviceQuality(3).responseTime(3).priceFairness(3).build();
            Review r3 = Review.builder().id(3L).rating(4).user(user).garage(garage)
                    .request(paidRequest).serviceQuality(4).responseTime(4).priceFairness(4).build();
            given(reviewRepository.findVisibleByGarageId(20L)).willReturn(List.of(r1, r2, r3));
            given(garageRepository.save(any())).willReturn(garage);

            svc.createReview(1L, validReq());

            verify(garageRepository).save(argThat(g ->
                    g.getRating().compareTo(new BigDecimal("4.0")) == 0
                    && g.getReviewCount() == 3));
        }
    }

    // ── getGarageReviews ──────────────────────────────────────────────────────

    @Nested @DisplayName("getGarageReviews")
    class GetGarageReviews {

        @Test @DisplayName("returns non-hidden reviews with user populated")
        void returnsVisibleReviews() {
            given(reviewRepository
                    .findByGarageIdAndIsHiddenFalseOrderByCreatedAtDesc(20L))
                    .willReturn(List.of(existingReview));

            List<ReviewDto> results = svc.getGarageReviews(20L);

            assertThat(results).hasSize(1);
            assertThat(results.get(0).getUserId()).isNotNull();
            assertThat(results.get(0).getUserId().getName()).isEqualTo("Alice");
        }

        @Test @DisplayName("returns empty list when no reviews")
        void emptyList() {
            given(reviewRepository
                    .findByGarageIdAndIsHiddenFalseOrderByCreatedAtDesc(20L))
                    .willReturn(List.of());

            assertThat(svc.getGarageReviews(20L)).isEmpty();
        }
    }

    // ── getMyReviews ──────────────────────────────────────────────────────────

    @Nested @DisplayName("getMyReviews")
    class GetMyReviews {

        @Test @DisplayName("returns user reviews with garage populated")
        void returnsUserReviews() {
            given(reviewRepository.findByUserIdOrderByCreatedAtDesc(1L))
                    .willReturn(List.of(existingReview));

            List<ReviewDto> results = svc.getMyReviews(1L);

            assertThat(results).hasSize(1);
            assertThat(results.get(0).getGarageId()).isNotNull();
            assertThat(results.get(0).getGarageId().getName()).isEqualTo("Quick Fix");
        }

        @Test @DisplayName("returns empty list when user has no reviews")
        void emptyList() {
            given(reviewRepository.findByUserIdOrderByCreatedAtDesc(99L))
                    .willReturn(List.of());

            assertThat(svc.getMyReviews(99L)).isEmpty();
        }
    }

    // ── respondToReview ───────────────────────────────────────────────────────

    @Nested @DisplayName("respondToReview")
    class RespondToReview {

        @Test @DisplayName("garage owner adds response, sets garageResponseAt")
        void addsResponse() {
            given(garageRepository.findByOwnerId(2L)).willReturn(Optional.of(garage));
            given(reviewRepository.findByIdAndGarageId(500L, 20L))
                    .willReturn(Optional.of(existingReview));
            given(reviewRepository.save(any())).willReturn(existingReview);

            ReviewDto result = svc.respondToReview(2L, 500L,
                    new RespondToReviewRequest("Thank you for your feedback!"));

            assertThat(result).isNotNull();
            verify(reviewRepository).save(argThat(r ->
                    "Thank you for your feedback!".equals(r.getGarageResponse())
                    && r.getGarageResponseAt() != null));
        }

        @Test @DisplayName("404 when review not found for garage")
        void reviewNotFoundForGarage() {
            given(garageRepository.findByOwnerId(2L)).willReturn(Optional.of(garage));
            given(reviewRepository.findByIdAndGarageId(999L, 20L))
                    .willReturn(Optional.empty());

            assertThatThrownBy(() -> svc.respondToReview(2L, 999L,
                    new RespondToReviewRequest("Thanks!")))
                    .isInstanceOf(ApiException.class)
                    .hasMessageContaining("Review not found");
        }

        @Test @DisplayName("404 when garage not found for owner")
        void garageNotFound() {
            given(garageRepository.findByOwnerId(99L)).willReturn(Optional.empty());

            assertThatThrownBy(() -> svc.respondToReview(99L, 500L,
                    new RespondToReviewRequest("Thanks!")))
                    .isInstanceOf(ApiException.class)
                    .hasMessageContaining("Garage not found");
        }
    }

    // ── deleteReview ──────────────────────────────────────────────────────────

    @Nested @DisplayName("deleteReview")
    class DeleteReview {

        @Test @DisplayName("user deletes own review and garage rating recalculated")
        void deletesAndRecalculates() {
            given(reviewRepository.findByIdAndUserId(500L, 1L))
                    .willReturn(Optional.of(existingReview));
            given(reviewRepository.findVisibleByGarageId(20L)).willReturn(List.of());
            given(garageRepository.save(any())).willReturn(garage);

            svc.deleteReview(1L, 500L);

            verify(reviewRepository).delete(existingReview);
            // After deletion with no remaining reviews → rating=0
            verify(garageRepository).save(argThat(g ->
                    g.getRating().compareTo(BigDecimal.ZERO) == 0
                    && g.getReviewCount() == 0));
        }

        @Test @DisplayName("404 when review not found for user (cross-user protection)")
        void notFoundForUser() {
            given(reviewRepository.findByIdAndUserId(500L, 99L))
                    .willReturn(Optional.empty());

            assertThatThrownBy(() -> svc.deleteReview(99L, 500L))
                    .isInstanceOf(ApiException.class)
                    .hasMessageContaining("Review not found");
        }
    }
}
