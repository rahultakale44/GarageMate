package com.garagemate.api.domain.quotation;

import com.garagemate.api.domain.garage.Garage;
import com.garagemate.api.domain.garage.GarageRepository;
import com.garagemate.api.domain.notification.NotificationService;
import com.garagemate.api.domain.notification.NotificationType;
import com.garagemate.api.domain.quotation.dto.*;
import com.garagemate.api.domain.request.AssistanceRequest;
import com.garagemate.api.domain.request.AssistanceRequestRepository;
import com.garagemate.api.domain.request.RequestStatus;
import com.garagemate.api.domain.user.UserRole;
import com.garagemate.api.exception.ApiException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.ArrayList;

/**
 * QuotationService — mirrors Node.js quotationController.ts.
 *
 * Endpoints:
 *   POST  /api/quotations                    createQuotation   (GARAGE_OWNER)
 *   POST  /api/quotations/{id}/send            sendQuotation     (GARAGE_OWNER)
 *   PATCH /api/quotations/{id}                updateQuotation   (GARAGE_OWNER)
 *   POST  /api/quotations/{id}/approve        approveQuotation  (USER)
 *   POST  /api/quotations/{id}/reject          rejectQuotation   (USER)
 *   GET   /api/quotations/{id}                getQuotation      (USER/GARAGE_OWNER/ADMIN)
 *   GET   /api/quotations/request/{requestId} getQuotationByRequest (USER/GARAGE_OWNER)
 *
 * Business rules preserved:
 * 1. Create: request must be INSPECTION_STARTED or MECHANIC_ARRIVED, garage's own.
 * 2. Total always server-calculated: labour + visiting + parts + tax - discount.
 * 3. Send: DRAFT → SENT, request → QUOTATION_SENT, notify user.
 * 4. Approve: only SENT, not expired; request → QUOTATION_APPROVED, notify garage.
 * 5. Reject: only SENT; sets rejectedAt + reason.
 * 6. Update: only DRAFT status.
 * 7. Get: user/garage/admin ownership check on individual; user/garage on by-request.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class QuotationService {

    private final QuotationRepository         quotationRepository;
    private final AssistanceRequestRepository requestRepository;
    private final GarageRepository            garageRepository;
    private final NotificationService         notificationService;

    // ── POST /api/quotations ────────────────────────────────────────────────────

    @Transactional
    public QuotationDto createQuotation(Long ownerId, CreateQuotationRequest req) {
        Garage garage = garageRepository.findByOwnerId(ownerId)
                .orElseThrow(() -> ApiException.notFound("Garage not found"));

        Long requestId = parseLongId(req.requestId(), "requestId");

        AssistanceRequest request = requestRepository
                .findByIdAndGarageId(requestId, garage.getId())
                .orElseThrow(() -> ApiException.notFound("Request not found"));

        // Request must be in INSPECTION_STARTED or MECHANIC_ARRIVED
        if (request.getStatus() != RequestStatus.INSPECTION_STARTED
                && request.getStatus() != RequestStatus.MECHANIC_ARRIVED) {
            throw ApiException.badRequest("Cannot create quotation at this stage");
        }

        // Duplicate prevention: one quotation per garage per request
        if (quotationRepository.existsByRequestIdAndGarageId(requestId, garage.getId())) {
            throw ApiException.badRequest(
                    "A quotation already exists for this request from your garage");
        }

        // Valid-until: provided or default +24h
        LocalDateTime validUntil = req.validUntil() != null && !req.validUntil().isBlank()
                ? LocalDateTime.parse(req.validUntil())
                : LocalDateTime.now().plusHours(24);

        Quotation quotation = Quotation.builder()
                .request(request)
                .garage(garage)
                .user(request.getUser())
                .inspectionNotes(req.inspectionNotes())
                .labourCharge(req.labourCharge())
                .visitingCharge(req.visitingCharge())
                .tax(req.tax() != null ? req.tax() : BigDecimal.ZERO)
                .discount(req.discount() != null ? req.discount() : BigDecimal.ZERO)
                .estimatedRepairTime(req.estimatedRepairTime())
                .terms(req.terms())
                .validUntil(validUntil)
                .status(QuotationStatus.DRAFT)
                .build();

        // Add parts
        if (req.parts() != null) {
            for (var p : req.parts()) {
                quotation.getParts().add(QuotationPart.builder()
                        .quotation(quotation)
                        .name(p.name())
                        .quantity(p.quantity())
                        .price(p.price())
                        .build());
            }
        }

        // Server-side total calculation — NEVER from frontend
        quotation.recalculateTotal();

        Quotation saved = quotationRepository.save(quotation);
        log.info("Quotation created id={} garageId={} requestId={} total={}",
                saved.getId(), garage.getId(), requestId, saved.getTotalAmount());
        return QuotationDto.from(saved, false);
    }

    // ── POST /api/quotations/{id}/send ────────────────────────────────────────

    @Transactional
    public QuotationDto sendQuotation(Long ownerId, Long quotationId) {
        Garage garage = garageRepository.findByOwnerId(ownerId)
                .orElseThrow(() -> ApiException.notFound("Garage not found"));

        Quotation quotation = quotationRepository
                .findByIdAndGarageId(quotationId, garage.getId())
                .orElseThrow(() -> ApiException.notFound("Quotation not found"));

        quotation.setStatus(QuotationStatus.SENT);
        quotationRepository.save(quotation);

        // Update request: QUOTATION_SENT + estimatedCost
        AssistanceRequest request = requestRepository
                .findById(quotation.getRequest().getId())
                .orElseThrow(() -> ApiException.notFound("Request not found"));
        request.setEstimatedCost(quotation.getTotalAmount());
        request.addStatusHistory(RequestStatus.QUOTATION_SENT, ownerId, null);
        requestRepository.save(request);

        // Notify user
        notificationService.createNotification(
                quotation.getUser().getId(), UserRole.USER,
                NotificationType.QUOTATION_RECEIVED,
                "Quotation Received",
                "You have received a quotation for ₹" + quotation.getTotalAmount(),
                "/user/requests/" + request.getId());

        log.info("Quotation {} sent — request {} → QUOTATION_SENT",
                quotationId, request.getId());
        return QuotationDto.from(quotation, true);
    }

    // ── GET /api/quotations/{id} ───────────────────────────────────────────────

    @Transactional(readOnly = true)
    public QuotationDto getQuotation(Long quotationId, Long principalId, String principalRole) {
        Quotation quotation = quotationRepository.findById(quotationId)
                .orElseThrow(() -> ApiException.notFound("Quotation not found"));

        boolean isUser = quotation.getUser().getId().equals(principalId);
        boolean isAdmin = "ADMIN".equals(principalRole);
        boolean isGarageOwner = false;

        if (!isUser && !isAdmin && quotation.getGarage() != null) {
            isGarageOwner = garageRepository.findByOwnerId(principalId)
                    .map(g -> g.getId().equals(quotation.getGarage().getId()))
                    .orElse(false);
        }

        if (!isUser && !isGarageOwner && !isAdmin) {
            throw ApiException.forbidden("Access denied");
        }

        return QuotationDto.from(quotation, true);
    }

    // ── GET /api/quotations/request/{requestId} ───────────────────────────────

    @Transactional(readOnly = true)
    public QuotationDto getQuotationByRequest(Long requestId, Long principalId) {
        Quotation quotation = quotationRepository
                .findFirstByRequestIdOrderByCreatedAtDesc(requestId)
                .orElseThrow(() -> ApiException.notFound("Quotation not found"));

        boolean isUser = quotation.getUser().getId().equals(principalId);
        boolean isGarageOwner = garageRepository.findByOwnerId(principalId)
                .map(g -> quotation.getGarage() != null
                        && g.getId().equals(quotation.getGarage().getId()))
                .orElse(false);

        if (!isUser && !isGarageOwner) {
            throw ApiException.forbidden("Access denied");
        }

        return QuotationDto.from(quotation, true);
    }

    // ── POST /api/quotations/{id}/approve ─────────────────────────────────────

    @Transactional
    public QuotationDto approveQuotation(Long quotationId, Long userId) {
        Quotation quotation = quotationRepository.findByIdAndUserId(quotationId, userId)
                .orElseThrow(() -> ApiException.notFound("Quotation not found"));

        if (quotation.getStatus() != QuotationStatus.SENT) {
            throw ApiException.badRequest("Quotation cannot be approved");
        }

        if (LocalDateTime.now().isAfter(quotation.getValidUntil())) {
            throw ApiException.badRequest("Quotation has expired");
        }

        quotation.setStatus(QuotationStatus.APPROVED);
        quotation.setApprovedAt(LocalDateTime.now());
        quotationRepository.save(quotation);

        // Update request: QUOTATION_APPROVED + finalCost
        AssistanceRequest request = requestRepository
                .findById(quotation.getRequest().getId())
                .orElseThrow(() -> ApiException.notFound("Request not found"));
        request.setFinalCost(quotation.getTotalAmount());
        request.addStatusHistory(RequestStatus.QUOTATION_APPROVED, userId, null);
        requestRepository.save(request);

        // Notify garage owner
        Long garageOwnerId = quotation.getGarage().getOwner() != null
                ? quotation.getGarage().getOwner().getId() : null;
        if (garageOwnerId != null) {
            notificationService.createNotification(
                    garageOwnerId, UserRole.GARAGE_OWNER,
                    NotificationType.QUOTATION_APPROVED,
                    "Quotation Approved",
                    "Customer has approved your quotation",
                    "/garage/requests/" + request.getId());
        }

        log.info("Quotation {} approved — request {} → QUOTATION_APPROVED",
                quotationId, request.getId());
        return QuotationDto.from(quotation, true);
    }

    // ── POST /api/quotations/{id}/reject ─────────────────────────────────────

    @Transactional
    public QuotationDto rejectQuotation(Long quotationId, Long userId,
                                         RejectQuotationRequest req) {
        Quotation quotation = quotationRepository.findByIdAndUserId(quotationId, userId)
                .orElseThrow(() -> ApiException.notFound("Quotation not found"));

        if (quotation.getStatus() != QuotationStatus.SENT) {
            throw ApiException.badRequest("Quotation cannot be rejected");
        }

        quotation.setStatus(QuotationStatus.REJECTED);
        quotation.setRejectedAt(LocalDateTime.now());
        quotation.setRejectionReason(req.reason());
        quotationRepository.save(quotation);

        log.info("Quotation {} rejected by userId={}", quotationId, userId);
        return QuotationDto.from(quotation, true);
    }

    // ── PATCH /api/quotations/{id} ────────────────────────────────────────────

    @Transactional
    public QuotationDto updateQuotation(Long ownerId, Long quotationId,
                                        CreateQuotationRequest req) {
        Garage garage = garageRepository.findByOwnerId(ownerId)
                .orElseThrow(() -> ApiException.notFound("Garage not found"));

        Quotation quotation = quotationRepository
                .findByIdAndGarageId(quotationId, garage.getId())
                .orElseThrow(() -> ApiException.notFound("Quotation not found"));

        if (quotation.getStatus() != QuotationStatus.DRAFT) {
            throw ApiException.badRequest("Cannot update sent quotation");
        }

        // Update fields
        quotation.setInspectionNotes(req.inspectionNotes());
        quotation.setLabourCharge(req.labourCharge());
        quotation.setVisitingCharge(req.visitingCharge());
        quotation.setTax(req.tax() != null ? req.tax() : BigDecimal.ZERO);
        quotation.setDiscount(req.discount() != null ? req.discount() : BigDecimal.ZERO);
        quotation.setEstimatedRepairTime(req.estimatedRepairTime());
        quotation.setTerms(req.terms());

        // Replace parts
        quotation.getParts().clear();
        if (req.parts() != null) {
            for (var p : req.parts()) {
                quotation.getParts().add(QuotationPart.builder()
                        .quotation(quotation)
                        .name(p.name())
                        .quantity(p.quantity())
                        .price(p.price())
                        .build());
            }
        }

        // Server-side total recalculation
        quotation.recalculateTotal();

        Quotation saved = quotationRepository.save(quotation);
        log.info("Quotation {} updated — total={}", quotationId, saved.getTotalAmount());
        return QuotationDto.from(saved, false);
    }

    // ── Helpers ────────────────────────────────────────────────────────────────

    private Long parseLongId(String id, String fieldName) {
        try {
            return Long.parseLong(id);
        } catch (NumberFormatException e) {
            throw ApiException.badRequest("Invalid " + fieldName + ": " + id);
        }
    }
}
