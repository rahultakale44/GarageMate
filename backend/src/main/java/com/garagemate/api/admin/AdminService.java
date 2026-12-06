package com.garagemate.api.admin;

import com.garagemate.api.admin.dto.*;
import com.garagemate.api.domain.complaint.Complaint;
import com.garagemate.api.domain.complaint.ComplaintRepository;
import com.garagemate.api.domain.complaint.ComplaintStatus;
import com.garagemate.api.domain.complaint.dto.ComplaintDto;
import com.garagemate.api.domain.garage.Garage;
import com.garagemate.api.domain.garage.GarageRepository;
import com.garagemate.api.domain.garage.GarageVerificationService;
import com.garagemate.api.domain.garage.dto.GarageDto;
import com.garagemate.api.domain.garage.VerificationStatus;
import com.garagemate.api.domain.notification.NotificationService;
import com.garagemate.api.domain.notification.NotificationType;
import com.garagemate.api.domain.payment.PaymentRepository;
import com.garagemate.api.domain.payment.dto.PaymentDto;
import com.garagemate.api.domain.request.AssistanceRequest;
import com.garagemate.api.domain.request.AssistanceRequestRepository;
import com.garagemate.api.domain.request.RequestStatus;
import com.garagemate.api.domain.request.dto.RequestDto;
import com.garagemate.api.domain.review.Review;
import com.garagemate.api.domain.review.ReviewRepository;
import com.garagemate.api.domain.review.ReviewService;
import com.garagemate.api.domain.review.dto.ReviewDto;
import com.garagemate.api.domain.user.User;
import com.garagemate.api.domain.user.UserRepository;
import com.garagemate.api.domain.user.UserRole;
import com.garagemate.api.domain.user.dto.UserDto;
import com.garagemate.api.exception.ApiException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;

/**
 * AdminService — orchestrates all admin operations.
 * Delegates garage verification transitions to GarageVerificationService
 * and review rating recalculation to ReviewService.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AdminService {

    private final UserRepository              userRepository;
    private final GarageRepository            garageRepository;
    private final GarageVerificationService   verificationService;
    private final AssistanceRequestRepository requestRepository;
    private final PaymentRepository           paymentRepository;
    private final ComplaintRepository         complaintRepository;
    private final ReviewRepository            reviewRepository;
    private final ReviewService               reviewService;
    private final NotificationService         notificationService;
    private final com.garagemate.api.integration.email.EmailService emailService;

    // ── Dashboard ─────────────────────────────────────────────────────────────

    @Transactional(readOnly = true)
    public DashboardStatsDto getDashboardStats() {
        long totalUsers          = userRepository.countByRole(UserRole.USER);
        long totalGarageOwners   = userRepository.countByRole(UserRole.GARAGE_OWNER);
        long totalGarages        = garageRepository.count();
        long verifiedGarages     = garageRepository.countByVerificationStatus(VerificationStatus.APPROVED);
        long pendingVerifications= garageRepository.countByVerificationStatus(VerificationStatus.PENDING);
        long underReviewGarages  = garageRepository.countByVerificationStatus(VerificationStatus.UNDER_REVIEW);
        long rejectedGarages     = garageRepository.countByVerificationStatus(VerificationStatus.REJECTED);
        long totalRequests       = requestRepository.count();

        // Active = not in terminal statuses
        long completedRequests = requestRepository.countByStatusIn(
                List.of(RequestStatus.CLOSED, RequestStatus.PAID, RequestStatus.SERVICE_COMPLETED));
        long activeRequests = totalRequests - completedRequests;

        double totalRevenue = paymentRepository.sumSuccessfulPayments().doubleValue();

        long pendingComplaints = complaintRepository.countByStatusIn(
                List.of(ComplaintStatus.OPEN, ComplaintStatus.UNDER_REVIEW));

        return DashboardStatsDto.builder()
                .totalUsers(totalUsers)
                .totalGarageOwners(totalGarageOwners)
                .totalGarages(totalGarages)
                .verifiedGarages(verifiedGarages)
                .pendingVerifications(pendingVerifications)
                .activeRequests(activeRequests)
                .completedRequests(completedRequests)
                .totalRequests(totalRequests)
                .totalRevenue(totalRevenue)
                .pendingComplaints(pendingComplaints)
                .verificationStats(DashboardStatsDto.VerificationStatsDto.builder()
                        .approved(verifiedGarages)
                        .pending(pendingVerifications)
                        .rejected(rejectedGarages)
                        .underReview(underReviewGarages)
                        .build())
                .build();
    }

    // ── Users ─────────────────────────────────────────────────────────────────

    @Transactional(readOnly = true)
    public AdminPageResponse<UserDto> getUsers(String search, int page, int limit) {
        PageRequest pageable = PageRequest.of(page - 1, limit);
        Page<User> result = userRepository.findByRoleAndSearch(
                UserRole.USER, blankToNull(search), pageable);
        return AdminPageResponse.of(
                result.getContent().stream().map(UserDto::from).toList(),
                result.getTotalElements(), page, limit);
    }

    @Transactional(readOnly = true)
    public AdminPageResponse<UserDto> getGarageOwners(String search, int page, int limit) {
        PageRequest pageable = PageRequest.of(page - 1, limit);
        Page<User> result = userRepository.findByRoleAndSearch(
                UserRole.GARAGE_OWNER, blankToNull(search), pageable);
        return AdminPageResponse.of(
                result.getContent().stream().map(UserDto::from).toList(),
                result.getTotalElements(), page, limit);
    }

    @Transactional
    public UserDto blockUser(Long userId) {
        User user = userRepository.findById(userId)
                .orElseThrow(() -> ApiException.notFound("User not found"));
        if (user.getRole() == UserRole.ADMIN) {
            throw ApiException.badRequest("Cannot block admin users");
        }
        user.setBlocked(!user.isBlocked());
        userRepository.save(user);
        log.info("User {} {} by admin", userId, user.isBlocked() ? "blocked" : "unblocked");
        return UserDto.from(user);
    }

    // ── Garage Verification ───────────────────────────────────────────────────

    @Transactional(readOnly = true)
    public List<GarageDto> getVerificationQueue(VerificationStatus status) {
        VerificationStatus filter = status != null ? status : VerificationStatus.PENDING;
        return garageRepository.findByVerificationStatus(
                        filter, PageRequest.of(0, 200, Sort.by("createdAt").ascending()))
                .getContent().stream().map(GarageDto::from).toList();
    }

    @Transactional(readOnly = true)
    public GarageDto getGarageVerificationDetails(Long garageId) {
        Garage garage = garageRepository.findById(garageId)
                .orElseThrow(() -> ApiException.notFound("Garage not found"));
        return GarageDto.from(garage);
    }

    @Transactional
    public GarageDto approveGarage(Long garageId, Long adminId) {
        Garage garage = verificationService.approve(garageId, adminId.toString());
        notificationService.createNotification(
                garage.getOwner().getId(), UserRole.GARAGE_OWNER,
                NotificationType.VERIFICATION_APPROVED,
                "Garage Verified",
                "Your garage has been verified and approved",
                "/garage/dashboard");

        // Verification approved email — async, mirrors MERN sendVerificationApprovedEmail
        emailService.sendGarageVerificationUpdate(
                garage.getOwner().getEmail(), garage.getName(), "APPROVED", null);

        return GarageDto.from(garage);
    }

    @Transactional
    public void rejectGarage(Long garageId, String reason, Long adminId) {
        Garage garage = verificationService.reject(garageId, reason, adminId.toString());
        notificationService.createNotification(
                garage.getOwner().getId(), UserRole.GARAGE_OWNER,
                NotificationType.VERIFICATION_REJECTED,
                "Garage Verification Rejected",
                "Your garage verification was not approved",
                "/garage/verification");

        // Verification rejected email — async, mirrors MERN sendVerificationRejectedEmail
        emailService.sendGarageVerificationUpdate(
                garage.getOwner().getEmail(), garage.getName(), "REJECTED", reason);
    }

    @Transactional
    public void requestGarageChanges(Long garageId, String notes, Long adminId) {
        Garage garage = verificationService.requestChanges(garageId, notes, adminId.toString());
        notificationService.createNotification(
                garage.getOwner().getId(), UserRole.GARAGE_OWNER,
                NotificationType.VERIFICATION_REJECTED,
                "Changes Requested",
                "Admin has requested changes to your garage profile",
                "/garage/verification");
    }

    @Transactional
    public void suspendGarage(Long garageId, String reason, Long adminId) {
        verificationService.suspend(garageId, reason, adminId.toString());
    }

    @Transactional
    public GarageDto reactivateGarage(Long garageId, String notes, Long adminId) {
        Garage garage = verificationService.reactivate(garageId, notes, adminId.toString());
        return GarageDto.from(garage);
    }

    // ── Requests ──────────────────────────────────────────────────────────────

    @Transactional(readOnly = true)
    public AdminPageResponse<RequestDto> getAllRequests(String status, int page, int limit) {
        PageRequest pageable = PageRequest.of(page - 1, limit,
                Sort.by(Sort.Direction.DESC, "createdAt"));
        Page<AssistanceRequest> result;
        if (status != null && !status.isBlank()) {
            RequestStatus rs;
            try { rs = RequestStatus.valueOf(status.toUpperCase()); }
            catch (IllegalArgumentException e) {
                throw ApiException.badRequest("Invalid status: " + status);
            }
            result = requestRepository.findByStatusOrderByCreatedAtDesc(rs, pageable);
        } else {
            result = requestRepository.findAllByOrderByCreatedAtDesc(pageable);
        }
        return AdminPageResponse.of(
                result.getContent().stream().map(RequestDto::from).toList(),
                result.getTotalElements(), page, limit);
    }

    // ── Payments ──────────────────────────────────────────────────────────────

    @Transactional(readOnly = true)
    public AdminPageResponse<PaymentDto> getAllPayments(int page, int limit) {
        PageRequest pageable = PageRequest.of(page - 1, limit,
                Sort.by(Sort.Direction.DESC, "createdAt"));
        var result = paymentRepository.findAllByOrderByCreatedAtDesc(pageable);
        return AdminPageResponse.of(
                result.getContent().stream().map(PaymentDto::from).toList(),
                result.getTotalElements(), page, limit);
    }

    // ── Complaints ────────────────────────────────────────────────────────────

    @Transactional(readOnly = true)
    public List<ComplaintDto> getAllComplaints(String status) {
        List<Complaint> complaints = status != null && !status.isBlank()
                ? complaintRepository.findByStatusOrderByCreatedAtDesc(
                        parseComplaintStatus(status))
                : complaintRepository.findAllByOrderByCreatedAtDesc();
        return complaints.stream().map(ComplaintDto::fromWithRefs).toList();
    }

    @Transactional
    public ComplaintDto resolveComplaint(Long complaintId, Long adminId,
                                         ResolveComplaintRequest req) {
        Complaint complaint = complaintRepository.findById(complaintId)
                .orElseThrow(() -> ApiException.notFound("Complaint not found"));

        User admin = userRepository.findById(adminId).orElseThrow();

        complaint.setStatus(ComplaintStatus.RESOLVED);
        complaint.setResolution(req.resolution());
        complaint.setAdminNotes(req.adminNotes());
        complaint.setResolvedBy(admin);
        complaint.setResolvedAt(LocalDateTime.now());
        complaintRepository.save(complaint);

        // Notify the user
        notificationService.createNotification(
                complaint.getUser().getId(), UserRole.USER,
                NotificationType.COMPLAINT_UPDATED,
                "Complaint Resolved",
                "Your complaint has been resolved",
                "/user/complaints/" + complaintId);

        log.info("Complaint {} resolved by adminId={}", complaintId, adminId);
        return ComplaintDto.fromFull(complaint);
    }

    // ── Reviews ───────────────────────────────────────────────────────────────

    @Transactional
    public ReviewDto hideReview(Long reviewId) {
        Review review = reviewRepository.findById(reviewId)
                .orElseThrow(() -> ApiException.notFound("Review not found"));

        review.setHidden(!review.isHidden());
        reviewRepository.save(review);

        // Recalculate garage rating after hide/unhide via ReviewService helper
        if (review.getGarage() != null) {
            reviewService.recalculateGarageRatingPublic(review.getGarage());
        }

        log.info("Review {} {} by admin", reviewId, review.isHidden() ? "hidden" : "visible");
        return ReviewDto.from(review);
    }

    // ── Helpers ───────────────────────────────────────────────────────────────

    private String blankToNull(String s) {
        return (s == null || s.isBlank()) ? null : s;
    }

    private ComplaintStatus parseComplaintStatus(String s) {
        try { return ComplaintStatus.valueOf(s.toUpperCase()); }
        catch (IllegalArgumentException e) {
            throw ApiException.badRequest("Invalid complaint status: " + s);
        }
    }
}
