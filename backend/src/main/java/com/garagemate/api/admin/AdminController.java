package com.garagemate.api.admin;

import com.garagemate.api.admin.dto.*;
import com.garagemate.api.common.ApiResponse;
import com.garagemate.api.domain.complaint.dto.ComplaintDto;
import com.garagemate.api.domain.garage.VerificationStatus;
import com.garagemate.api.domain.garage.dto.GarageDto;
import com.garagemate.api.domain.payment.dto.PaymentDto;
import com.garagemate.api.domain.request.dto.RequestDto;
import com.garagemate.api.domain.review.dto.ReviewDto;
import com.garagemate.api.domain.user.dto.UserDto;
import com.garagemate.api.security.UserPrincipal;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * Admin endpoints — mirrors Node.js adminRoutes.ts exactly.
 * All routes require ADMIN role (enforced with @PreAuthorize).
 *
 * GET  /api/admin/dashboard
 * GET  /api/admin/users
 * GET  /api/admin/garage-owners
 * PATCH /api/admin/users/:id/block
 * GET  /api/admin/verifications
 * GET  /api/admin/garages/:id
 * PATCH /api/admin/garages/:id/approve
 * PATCH /api/admin/garages/:id/reject
 * PATCH /api/admin/garages/:id/request-changes
 * PATCH /api/admin/garages/:id/suspend
 * PATCH /api/admin/garages/:id/reactivate
 * GET  /api/admin/requests
 * GET  /api/admin/payments
 * GET  /api/admin/complaints
 * PATCH /api/admin/complaints/:id/resolve
 * PATCH /api/admin/reviews/:id/hide
 */
@RestController
@RequestMapping("/api/admin")
@PreAuthorize("hasRole('ADMIN')")
@RequiredArgsConstructor
public class AdminController {

    private final AdminService adminService;

    // ── Dashboard ─────────────────────────────────────────────────────────────

    @GetMapping("/dashboard")
    public ResponseEntity<ApiResponse<DashboardStatsDto>> getDashboardStats() {
        return ResponseEntity.ok(ApiResponse.success(adminService.getDashboardStats()));
    }

    // ── Users ─────────────────────────────────────────────────────────────────

    @GetMapping("/users")
    public ResponseEntity<ApiResponse<AdminPageResponse<UserDto>>> getUsers(
            @RequestParam(required = false) String search,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "20") int limit) {

        return ResponseEntity.ok(ApiResponse.success(
                adminService.getUsers(search, page, limit)));
    }

    @GetMapping("/garage-owners")
    public ResponseEntity<ApiResponse<AdminPageResponse<UserDto>>> getGarageOwners(
            @RequestParam(required = false) String search,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "20") int limit) {

        return ResponseEntity.ok(ApiResponse.success(
                adminService.getGarageOwners(search, page, limit)));
    }

    @PatchMapping("/users/{id}/block")
    public ResponseEntity<ApiResponse<UserDto>> blockUser(@PathVariable Long id) {
        UserDto dto = adminService.blockUser(id);
        boolean isBlocked = dto.isBlocked();
        return ResponseEntity.ok(ApiResponse.success(
                "User " + (isBlocked ? "blocked" : "unblocked") + " successfully", dto));
    }

    // ── Garage Verification ───────────────────────────────────────────────────

    @GetMapping("/verifications")
    public ResponseEntity<ApiResponse<List<GarageDto>>> getVerificationQueue(
            @RequestParam(required = false) VerificationStatus status) {

        return ResponseEntity.ok(ApiResponse.success(
                adminService.getVerificationQueue(status)));
    }

    @GetMapping("/garages/{id}")
    public ResponseEntity<ApiResponse<GarageDto>> getGarageVerificationDetails(
            @PathVariable Long id) {

        return ResponseEntity.ok(ApiResponse.success(
                adminService.getGarageVerificationDetails(id)));
    }

    @PatchMapping("/garages/{id}/approve")
    public ResponseEntity<ApiResponse<GarageDto>> approveGarage(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable Long id) {

        GarageDto dto = adminService.approveGarage(id, principal.getUserId());
        return ResponseEntity.ok(ApiResponse.success("Garage approved successfully", dto));
    }

    @PatchMapping("/garages/{id}/reject")
    public ResponseEntity<ApiResponse<Void>> rejectGarage(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable Long id,
            @RequestBody GarageActionRequest req) {

        adminService.rejectGarage(id, req.message(), principal.getUserId());
        return ResponseEntity.ok(ApiResponse.success("Garage rejected"));
    }

    @PatchMapping("/garages/{id}/request-changes")
    public ResponseEntity<ApiResponse<Void>> requestGarageChanges(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable Long id,
            @RequestBody GarageActionRequest req) {

        adminService.requestGarageChanges(id, req.message(), principal.getUserId());
        return ResponseEntity.ok(ApiResponse.success("Change request sent"));
    }

    @PatchMapping("/garages/{id}/suspend")
    public ResponseEntity<ApiResponse<Void>> suspendGarage(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable Long id,
            @RequestBody GarageActionRequest req) {

        adminService.suspendGarage(id, req.message(), principal.getUserId());
        return ResponseEntity.ok(ApiResponse.success("Garage suspended"));
    }

    @PatchMapping("/garages/{id}/reactivate")
    public ResponseEntity<ApiResponse<GarageDto>> reactivateGarage(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable Long id,
            @RequestBody(required = false) GarageActionRequest req) {

        String notes = req != null ? req.message() : null;
        GarageDto dto = adminService.reactivateGarage(id, notes, principal.getUserId());
        return ResponseEntity.ok(ApiResponse.success("Garage reactivated", dto));
    }

    // ── Requests ──────────────────────────────────────────────────────────────

    @GetMapping("/requests")
    public ResponseEntity<ApiResponse<AdminPageResponse<RequestDto>>> getAllRequests(
            @RequestParam(required = false) String status,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "20") int limit) {

        return ResponseEntity.ok(ApiResponse.success(
                adminService.getAllRequests(status, page, limit)));
    }

    // ── Payments ──────────────────────────────────────────────────────────────

    @GetMapping("/payments")
    public ResponseEntity<ApiResponse<AdminPageResponse<PaymentDto>>> getAllPayments(
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "20") int limit) {

        return ResponseEntity.ok(ApiResponse.success(
                adminService.getAllPayments(page, limit)));
    }

    // ── Complaints ────────────────────────────────────────────────────────────

    @GetMapping("/complaints")
    public ResponseEntity<ApiResponse<List<ComplaintDto>>> getAllComplaints(
            @RequestParam(required = false) String status) {

        return ResponseEntity.ok(ApiResponse.success(
                adminService.getAllComplaints(status)));
    }

    @PatchMapping("/complaints/{id}/resolve")
    public ResponseEntity<ApiResponse<ComplaintDto>> resolveComplaint(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable Long id,
            @Valid @RequestBody ResolveComplaintRequest req) {

        ComplaintDto dto = adminService.resolveComplaint(id, principal.getUserId(), req);
        return ResponseEntity.ok(ApiResponse.success("Complaint resolved", dto));
    }

    // ── Reviews ───────────────────────────────────────────────────────────────

    @PatchMapping("/reviews/{id}/hide")
    public ResponseEntity<ApiResponse<ReviewDto>> hideReview(@PathVariable Long id) {
        ReviewDto dto = adminService.hideReview(id);
        boolean isHidden = dto.isHidden();
        return ResponseEntity.ok(ApiResponse.success(
                "Review " + (isHidden ? "hidden" : "visible"), dto));
    }
}
