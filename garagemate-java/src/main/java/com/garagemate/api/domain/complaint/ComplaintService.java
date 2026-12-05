package com.garagemate.api.domain.complaint;

import com.garagemate.api.domain.complaint.dto.ComplaintDto;
import com.garagemate.api.domain.complaint.dto.CreateComplaintRequest;
import com.garagemate.api.domain.request.AssistanceRequest;
import com.garagemate.api.domain.request.AssistanceRequestRepository;
import com.garagemate.api.domain.user.User;
import com.garagemate.api.domain.user.UserRepository;
import com.garagemate.api.domain.user.UserRole;
import com.garagemate.api.exception.ApiException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/**
 * ComplaintService — mirrors Node.js complaintController.ts exactly.
 *
 * Three operations:
 *   createComplaint   POST /   (USER only)
 *   getMyComplaints   GET /my  (USER only)
 *   getComplaint      GET /:id (USER owner or ADMIN)
 *
 * Business rules:
 *  - Request must exist and belong to the submitting user.
 *  - garageId is copied from the request (may be null for broadcast requests).
 *  - Status defaults to OPEN on creation.
 *  - Owner or ADMIN can view a single complaint.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ComplaintService {

    private final ComplaintRepository         complaintRepository;
    private final AssistanceRequestRepository requestRepository;
    private final UserRepository              userRepository;

    // ── POST /api/complaints ─────────────────────────────────────────────────

    @Transactional
    public ComplaintDto createComplaint(Long userId, CreateComplaintRequest req) {
        // Request must belong to this user
        AssistanceRequest request = requestRepository
                .findByIdAndUserId(req.requestId(), userId)
                .orElseThrow(() -> ApiException.notFound("Request not found"));

        User user = userRepository.findById(userId).orElseThrow();

        Complaint complaint = Complaint.builder()
                .user(user)
                .request(request)
                .garage(request.getGarage())   // may be null for broadcast requests
                .category(req.category())
                .description(req.description())
                .status(ComplaintStatus.OPEN)
                .build();

        Complaint saved = complaintRepository.save(complaint);
        log.info("Complaint created id={} userId={} requestId={}",
                saved.getId(), userId, req.requestId());
        return ComplaintDto.from(saved);
    }

    // ── GET /api/complaints/my ───────────────────────────────────────────────

    @Transactional(readOnly = true)
    public List<ComplaintDto> getMyComplaints(Long userId) {
        return complaintRepository
                .findByUserIdOrderByCreatedAtDesc(userId)
                .stream().map(ComplaintDto::fromWithRefs).toList();
    }

    // ── GET /api/complaints/:id ──────────────────────────────────────────────

    @Transactional(readOnly = true)
    public ComplaintDto getComplaint(Long complaintId, Long principalId, UserRole role) {
        Complaint complaint = complaintRepository.findById(complaintId)
                .orElseThrow(() -> ApiException.notFound("Complaint not found"));

        boolean isOwner = complaint.getUser() != null
                && complaint.getUser().getId().equals(principalId);
        boolean isAdmin = role == UserRole.ADMIN;

        if (!isOwner && !isAdmin) {
            throw ApiException.forbidden("Access denied");
        }

        return ComplaintDto.fromFull(complaint);
    }
}
