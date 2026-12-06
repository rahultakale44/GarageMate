package com.garagemate.api.domain.complaint;

import com.garagemate.api.common.ApiResponse;
import com.garagemate.api.domain.complaint.dto.ComplaintDto;
import com.garagemate.api.domain.complaint.dto.CreateComplaintRequest;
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
 * Complaint endpoints — mirrors Node.js complaintRoutes.ts exactly.
 *
 * All routes require authentication (router.use(authenticate)).
 *
 * POST /api/complaints        (USER)
 * GET  /api/complaints/my     (USER)
 * GET  /api/complaints/:id    (USER owner or ADMIN)
 *
 * Path ordering: /my declared before /:id to prevent 'my' matching as an ID.
 */
@RestController
@RequestMapping("/api/complaints")
@RequiredArgsConstructor
public class ComplaintController {

    private final ComplaintService complaintService;

    // ── POST /api/complaints ─────────────────────────────────────────────────

    @PostMapping
    @PreAuthorize("hasRole('USER')")
    public ResponseEntity<ApiResponse<ComplaintDto>> createComplaint(
            @AuthenticationPrincipal UserPrincipal principal,
            @Valid @RequestBody CreateComplaintRequest req) {

        ComplaintDto dto = complaintService.createComplaint(principal.getUserId(), req);
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.success("Complaint submitted successfully", dto));
    }

    // ── GET /api/complaints/my ───────────────────────────────────────────────

    @GetMapping("/my")
    @PreAuthorize("hasRole('USER')")
    public ResponseEntity<ApiResponse<List<ComplaintDto>>> getMyComplaints(
            @AuthenticationPrincipal UserPrincipal principal) {

        List<ComplaintDto> dtos = complaintService.getMyComplaints(principal.getUserId());
        return ResponseEntity.ok(ApiResponse.success(dtos));
    }

    // ── GET /api/complaints/:id ──────────────────────────────────────────────

    @GetMapping("/{id}")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<ApiResponse<ComplaintDto>> getComplaint(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable Long id) {

        ComplaintDto dto = complaintService.getComplaint(
                id, principal.getUserId(), principal.getRole());
        return ResponseEntity.ok(ApiResponse.success(dto));
    }
}
