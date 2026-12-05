package com.garagemate.api.admin;

import com.garagemate.api.admin.dto.*;
import com.garagemate.api.domain.complaint.Complaint;
import com.garagemate.api.domain.complaint.ComplaintRepository;
import com.garagemate.api.domain.complaint.ComplaintStatus;
import com.garagemate.api.domain.complaint.dto.ComplaintDto;
import com.garagemate.api.domain.garage.*;
import com.garagemate.api.domain.notification.NotificationService;
import com.garagemate.api.domain.payment.Payment;
import com.garagemate.api.domain.payment.PaymentRepository;
import com.garagemate.api.domain.payment.PaymentStatus;
import com.garagemate.api.domain.payment.PaymentType;
import com.garagemate.api.domain.request.AssistanceRequest;
import com.garagemate.api.domain.request.AssistanceRequestRepository;
import com.garagemate.api.domain.request.IssueCategory;
import com.garagemate.api.domain.request.RequestStatus;
import com.garagemate.api.domain.request.Urgency;
import com.garagemate.api.domain.review.Review;
import com.garagemate.api.domain.review.ReviewRepository;
import com.garagemate.api.domain.review.ReviewService;
import com.garagemate.api.domain.user.User;
import com.garagemate.api.domain.user.UserRepository;
import com.garagemate.api.domain.user.UserRole;
import com.garagemate.api.exception.ApiException;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
@DisplayName("AdminService")
class AdminServiceTest {

    @Mock private UserRepository              userRepository;
    @Mock private GarageRepository            garageRepository;
    @Mock private GarageVerificationService   verificationService;
    @Mock private AssistanceRequestRepository requestRepository;
    @Mock private PaymentRepository           paymentRepository;
    @Mock private ComplaintRepository         complaintRepository;
    @Mock private ReviewRepository            reviewRepository;
    @Mock private ReviewService               reviewService;
    @Mock private NotificationService         notificationService;
    @Mock private com.garagemate.api.integration.email.EmailService emailService;

    @InjectMocks private AdminService svc;

    private User user;
    private User garageOwner;
    private User admin;
    private Garage garage;
    private AssistanceRequest request;
    private Complaint openComplaint;
    private Review review;

    @BeforeEach
    void setUp() {
        user = User.builder().id(1L).name("Alice").email("alice@test.com")
                .role(UserRole.USER).build();
        garageOwner = User.builder().id(2L).name("Owner").email("owner@test.com")
                .role(UserRole.GARAGE_OWNER).build();
        admin = User.builder().id(99L).name("Admin").email("admin@test.com")
                .role(UserRole.ADMIN).build();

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
        garage.setVerificationStatus(VerificationStatus.PENDING);
        garage.setAvailable(true);
        garage.setRating(BigDecimal.ZERO);
        garage.setReviewCount(0);
        garage.setVisitingCharge(new BigDecimal("99.00"));
        garage.setServices(new ArrayList<>());
        garage.setSupportedVehicleTypes(new ArrayList<>());
        garage.setImages(new ArrayList<>());
        garage.setServicePricing(new ArrayList<>());
        garage.setVerificationHistory(new ArrayList<>());

        request = new AssistanceRequest();
        request.setId(100L);
        request.setUser(user);
        request.setGarage(garage);
        request.setIssueCategory(IssueCategory.TYRE_PUNCTURE);
        request.setIssueDescription("Flat tyre");
        request.setLatitude(new BigDecimal("12.9716"));
        request.setLongitude(new BigDecimal("77.5946"));
        request.setAddress("Test Location");
        request.setStatus(RequestStatus.PAID);
        request.setUrgency(Urgency.MEDIUM);
        request.setBookingFee(new BigDecimal("99.00"));
        request.setIssueImages(new ArrayList<>());
        request.setStatusHistory(new ArrayList<>());

        openComplaint = Complaint.builder()
                .id(500L).user(user).request(request).garage(garage)
                .category("SERVICE_QUALITY").description("Bad service")
                .status(ComplaintStatus.OPEN).build();

        review = Review.builder()
                .id(300L).user(user).garage(garage).request(request)
                .rating(4).serviceQuality(4).responseTime(5).priceFairness(4)
                .build();
    }

    // ── getDashboardStats ─────────────────────────────────────────────────────

    @Nested @DisplayName("getDashboardStats")
    class GetDashboardStats {

        @Test @DisplayName("returns aggregated stats from all repositories")
        void returnsStats() {
            given(userRepository.countByRole(UserRole.USER)).willReturn(50L);
            given(userRepository.countByRole(UserRole.GARAGE_OWNER)).willReturn(10L);
            given(garageRepository.count()).willReturn(10L);
            given(garageRepository.countByVerificationStatus(VerificationStatus.APPROVED)).willReturn(8L);
            given(garageRepository.countByVerificationStatus(VerificationStatus.PENDING)).willReturn(2L);
            given(garageRepository.countByVerificationStatus(VerificationStatus.UNDER_REVIEW)).willReturn(1L);
            given(garageRepository.countByVerificationStatus(VerificationStatus.REJECTED)).willReturn(0L);
            given(requestRepository.count()).willReturn(100L);
            given(requestRepository.countByStatusIn(any())).willReturn(60L);
            given(paymentRepository.sumSuccessfulPayments()).willReturn(new BigDecimal("9800.00"));
            given(complaintRepository.countByStatusIn(any())).willReturn(5L);

            DashboardStatsDto stats = svc.getDashboardStats();

            assertThat(stats.getTotalUsers()).isEqualTo(50L);
            assertThat(stats.getTotalGarages()).isEqualTo(10L);
            assertThat(stats.getVerifiedGarages()).isEqualTo(8L);
            assertThat(stats.getPendingVerifications()).isEqualTo(2L);
            assertThat(stats.getTotalRevenue()).isEqualTo(9800.0);
            assertThat(stats.getPendingComplaints()).isEqualTo(5L);
            assertThat(stats.getActiveRequests()).isEqualTo(40L); // 100 - 60
            assertThat(stats.getVerificationStats().getApproved()).isEqualTo(8L);
        }
    }

    // ── getUsers / getGarageOwners ─────────────────────────────────────────────

    @Nested @DisplayName("getUsers / getGarageOwners")
    class GetUsers {

        @Test @DisplayName("returns paginated users with correct pagination metadata")
        void returnsPaginatedUsers() {
            Page<User> page = new PageImpl<>(List.of(user), Pageable.ofSize(20), 1);
            given(userRepository.findByRoleAndSearch(eq(UserRole.USER), isNull(), any()))
                    .willReturn(page);

            AdminPageResponse<com.garagemate.api.domain.user.dto.UserDto> result =
                    svc.getUsers(null, 1, 20);

            assertThat(result.getData()).hasSize(1);
            assertThat(result.getPagination().getTotal()).isEqualTo(1L);
            assertThat(result.getPagination().getPage()).isEqualTo(1);
        }

        @Test @DisplayName("search string is passed to repository (non-blank)")
        void searchPassedThrough() {
            Page<User> page = new PageImpl<>(List.of(), Pageable.ofSize(20), 0);
            given(userRepository.findByRoleAndSearch(eq(UserRole.USER), eq("alice"), any()))
                    .willReturn(page);

            svc.getUsers("alice", 1, 20);

            verify(userRepository).findByRoleAndSearch(eq(UserRole.USER), eq("alice"), any());
        }

        @Test @DisplayName("blank search converted to null (no filter)")
        void blankSearchBecomesNull() {
            Page<User> page = new PageImpl<>(List.of(), Pageable.ofSize(20), 0);
            given(userRepository.findByRoleAndSearch(eq(UserRole.USER), isNull(), any()))
                    .willReturn(page);

            svc.getUsers("   ", 1, 20);

            verify(userRepository).findByRoleAndSearch(eq(UserRole.USER), isNull(), any());
        }

        @Test @DisplayName("getGarageOwners uses GARAGE_OWNER role filter")
        void garageOwnersUseCorrectRole() {
            Page<User> page = new PageImpl<>(List.of(garageOwner), Pageable.ofSize(20), 1);
            given(userRepository.findByRoleAndSearch(eq(UserRole.GARAGE_OWNER), isNull(), any()))
                    .willReturn(page);

            AdminPageResponse<com.garagemate.api.domain.user.dto.UserDto> result =
                    svc.getGarageOwners(null, 1, 20);

            assertThat(result.getData()).hasSize(1);
        }
    }

    // ── blockUser ─────────────────────────────────────────────────────────────

    @Nested @DisplayName("blockUser")
    class BlockUser {

        @Test @DisplayName("toggles isBlocked on user")
        void togglesBlock() {
            given(userRepository.findById(1L)).willReturn(Optional.of(user));
            given(userRepository.save(any())).willReturn(user);

            svc.blockUser(1L);

            verify(userRepository).save(argThat(u -> u.isBlocked()));
        }

        @Test @DisplayName("cannot block an ADMIN user")
        void cannotBlockAdmin() {
            given(userRepository.findById(99L)).willReturn(Optional.of(admin));

            assertThatThrownBy(() -> svc.blockUser(99L))
                    .isInstanceOf(ApiException.class)
                    .hasMessageContaining("Cannot block admin");
        }

        @Test @DisplayName("404 when user not found")
        void notFound() {
            given(userRepository.findById(999L)).willReturn(Optional.empty());

            assertThatThrownBy(() -> svc.blockUser(999L))
                    .isInstanceOf(ApiException.class)
                    .hasMessageContaining("User not found");
        }
    }

    // ── Garage verification ───────────────────────────────────────────────────

    @Nested @DisplayName("Garage verification")
    class GarageVerification {

        @Test @DisplayName("approveGarage delegates to verificationService, notifies owner, sends email")
        void approveDelegatesAndNotifies() {
            garage.setVerificationStatus(VerificationStatus.APPROVED);
            garageOwner.setEmail("owner@test.com");
            given(verificationService.approve(20L, "99")).willReturn(garage);

            svc.approveGarage(20L, 99L);

            verify(verificationService).approve(20L, "99");
            verify(notificationService).createNotification(
                    eq(2L), eq(UserRole.GARAGE_OWNER), eq("VERIFICATION_APPROVED"),
                    any(), any(), any());
            // Verification approved email sent to garage owner
            verify(emailService).sendGarageVerificationUpdate(
                    eq("owner@test.com"), eq("Quick Fix"), eq("APPROVED"), isNull());
        }

        @Test @DisplayName("rejectGarage delegates, notifies, and sends rejected email with reason")
        void rejectDelegatesAndNotifies() {
            garageOwner.setEmail("owner@test.com");
            given(verificationService.reject(20L, "Missing documents", "99"))
                    .willReturn(garage);

            svc.rejectGarage(20L, "Missing documents", 99L);

            verify(verificationService).reject(20L, "Missing documents", "99");
            verify(notificationService).createNotification(
                    eq(2L), eq(UserRole.GARAGE_OWNER), eq("VERIFICATION_REJECTED"),
                    any(), any(), any());
            // Verification rejected email includes reason
            verify(emailService).sendGarageVerificationUpdate(
                    eq("owner@test.com"), eq("Quick Fix"), eq("REJECTED"),
                    eq("Missing documents"));
        }

        @Test @DisplayName("suspendGarage delegates to verificationService")
        void suspendDelegates() {
            given(verificationService.suspend(20L, "Policy violation", "99"))
                    .willReturn(garage);

            svc.suspendGarage(20L, "Policy violation", 99L);

            verify(verificationService).suspend(20L, "Policy violation", "99");
        }

        @Test @DisplayName("reactivateGarage delegates and returns updated garage DTO")
        void reactivateDelegates() {
            garage.setVerificationStatus(VerificationStatus.APPROVED);
            given(verificationService.reactivate(20L, "Reinstated", "99"))
                    .willReturn(garage);

            svc.reactivateGarage(20L, "Reinstated", 99L);

            verify(verificationService).reactivate(20L, "Reinstated", "99");
        }

        @Test @DisplayName("getVerificationQueue returns PENDING garages by default")
        void queueDefaultsPending() {
            Page<Garage> page = new PageImpl<>(List.of(garage));
            given(garageRepository.findByVerificationStatus(eq(VerificationStatus.PENDING), any()))
                    .willReturn(page);

            svc.getVerificationQueue(null);

            verify(garageRepository).findByVerificationStatus(eq(VerificationStatus.PENDING), any());
        }

        @Test @DisplayName("getGarageVerificationDetails returns garage DTO")
        void detailsReturnsDto() {
            given(garageRepository.findById(20L)).willReturn(Optional.of(garage));

            var result = svc.getGarageVerificationDetails(20L);

            assertThat(result).isNotNull();
        }
    }

    // ── Requests ──────────────────────────────────────────────────────────────

    @Nested @DisplayName("getAllRequests")
    class GetAllRequests {

        @Test @DisplayName("returns all requests when no status filter")
        void noFilter() {
            Page<AssistanceRequest> page = new PageImpl<>(List.of(request));
            given(requestRepository.findAllByOrderByCreatedAtDesc(any())).willReturn(page);

            AdminPageResponse<com.garagemate.api.domain.request.dto.RequestDto> result =
                    svc.getAllRequests(null, 1, 20);

            assertThat(result.getData()).hasSize(1);
        }

        @Test @DisplayName("filters by status when provided")
        void withStatusFilter() {
            Page<AssistanceRequest> page = new PageImpl<>(List.of(request));
            given(requestRepository.findByStatusOrderByCreatedAtDesc(
                    eq(RequestStatus.PAID), any())).willReturn(page);

            svc.getAllRequests("PAID", 1, 20);

            verify(requestRepository).findByStatusOrderByCreatedAtDesc(
                    eq(RequestStatus.PAID), any());
        }

        @Test @DisplayName("invalid status string throws 400")
        void invalidStatusThrows() {
            assertThatThrownBy(() -> svc.getAllRequests("BOGUS", 1, 20))
                    .isInstanceOf(ApiException.class)
                    .hasMessageContaining("Invalid status");
        }
    }

    // ── Complaints ────────────────────────────────────────────────────────────

    @Nested @DisplayName("Admin complaints")
    class AdminComplaints {

        @Test @DisplayName("getAllComplaints with no filter returns all complaints")
        void noFilter() {
            given(complaintRepository.findAllByOrderByCreatedAtDesc())
                    .willReturn(List.of(openComplaint));

            List<ComplaintDto> result = svc.getAllComplaints(null);

            assertThat(result).hasSize(1);
        }

        @Test @DisplayName("getAllComplaints with status filter")
        void withStatusFilter() {
            given(complaintRepository.findByStatusOrderByCreatedAtDesc(ComplaintStatus.OPEN))
                    .willReturn(List.of(openComplaint));

            List<ComplaintDto> result = svc.getAllComplaints("OPEN");

            assertThat(result).hasSize(1);
        }

        @Test @DisplayName("resolveComplaint sets RESOLVED status and notifies user")
        void resolveComplaint() {
            given(complaintRepository.findById(500L)).willReturn(Optional.of(openComplaint));
            given(userRepository.findById(99L)).willReturn(Optional.of(admin));
            given(complaintRepository.save(any())).willReturn(openComplaint);

            ComplaintDto result = svc.resolveComplaint(500L, 99L,
                    new ResolveComplaintRequest("Refund issued", "Reviewed and approved"));

            assertThat(result).isNotNull();
            verify(complaintRepository).save(argThat(c ->
                    c.getStatus() == ComplaintStatus.RESOLVED
                    && "Refund issued".equals(c.getResolution())
                    && c.getResolvedAt() != null));
            verify(notificationService).createNotification(
                    eq(1L), eq(UserRole.USER), eq("COMPLAINT_UPDATED"),
                    any(), any(), any());
        }

        @Test @DisplayName("resolveComplaint 404 when complaint not found")
        void resolveNotFound() {
            given(complaintRepository.findById(999L)).willReturn(Optional.empty());

            assertThatThrownBy(() -> svc.resolveComplaint(999L, 99L,
                    new ResolveComplaintRequest("Resolution", null)))
                    .isInstanceOf(ApiException.class)
                    .hasMessageContaining("Complaint not found");
        }
    }

    // ── Reviews ───────────────────────────────────────────────────────────────

    @Nested @DisplayName("hideReview")
    class HideReview {

        @Test @DisplayName("toggles isHidden and recalculates garage rating")
        void togglesHidden() {
            given(reviewRepository.findById(300L)).willReturn(Optional.of(review));
            given(reviewRepository.save(any())).willReturn(review);

            svc.hideReview(300L);

            verify(reviewRepository).save(argThat(r -> r.isHidden()));
            verify(reviewService).recalculateGarageRatingPublic(garage);
        }

        @Test @DisplayName("404 when review not found")
        void notFound() {
            given(reviewRepository.findById(999L)).willReturn(Optional.empty());

            assertThatThrownBy(() -> svc.hideReview(999L))
                    .isInstanceOf(ApiException.class)
                    .hasMessageContaining("Review not found");
        }
    }
}
