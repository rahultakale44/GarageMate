package com.garagemate.api.domain.quotation;

import com.garagemate.api.common.ApiResponse;
import com.garagemate.api.domain.quotation.dto.*;
import com.garagemate.api.security.UserPrincipal;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

/**
 * Quotation endpoints — mirrors Node.js quotationRoutes.ts exactly.
 *
 * GARAGE_OWNER:
 *   POST  /api/quotations
 *   POST  /api/quotations/{id}/send
 *   PATCH /api/quotations/{id}
 *
 * USER:
 *   POST  /api/quotations/{id}/approve
 *   POST  /api/quotations/{id}/reject
 *
 * ANY (ownership-checked in service):
 *   GET   /api/quotations/{id}
 *   GET   /api/quotations/request/{requestId}
 *
 * Path ordering: /request/{requestId} declared before /{id} to prevent
 * 'request' being matched as an ID value.
 */
@RestController
@RequestMapping("/api/quotations")
@RequiredArgsConstructor
public class QuotationController {

    private final QuotationService quotationService;

    // ── POST /api/quotations ──────────────────────────────────────────────────

    @PostMapping
    @PreAuthorize("hasRole('GARAGE_OWNER')")
    public ResponseEntity<ApiResponse<QuotationDto>> createQuotation(
            @AuthenticationPrincipal UserPrincipal principal,
            @Valid @RequestBody CreateQuotationRequest req) {

        QuotationDto dto = quotationService.createQuotation(
                principal.getUserId(), req);
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.success("Quotation created successfully", dto));
    }

    // ── POST /api/quotations/{id}/send ────────────────────────────────────────

    @PostMapping("/{id}/send")
    @PreAuthorize("hasRole('GARAGE_OWNER')")
    public ResponseEntity<ApiResponse<QuotationDto>> sendQuotation(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable Long id) {

        QuotationDto dto = quotationService.sendQuotation(
                principal.getUserId(), id);
        return ResponseEntity.ok(ApiResponse.success("Quotation sent to customer", dto));
    }

    // ── PATCH /api/quotations/{id} ────────────────────────────────────────────

    @PatchMapping("/{id}")
    @PreAuthorize("hasRole('GARAGE_OWNER')")
    public ResponseEntity<ApiResponse<QuotationDto>> updateQuotation(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable Long id,
            @Valid @RequestBody CreateQuotationRequest req) {

        QuotationDto dto = quotationService.updateQuotation(
                principal.getUserId(), id, req);
        return ResponseEntity.ok(ApiResponse.success("Quotation updated successfully", dto));
    }

    // ── POST /api/quotations/{id}/approve ─────────────────────────────────────

    @PostMapping("/{id}/approve")
    @PreAuthorize("hasRole('USER')")
    public ResponseEntity<ApiResponse<QuotationDto>> approveQuotation(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable Long id) {

        QuotationDto dto = quotationService.approveQuotation(
                id, principal.getUserId());
        return ResponseEntity.ok(ApiResponse.success("Quotation approved successfully", dto));
    }

    // ── POST /api/quotations/{id}/reject ─────────────────────────────────────

    @PostMapping("/{id}/reject")
    @PreAuthorize("hasRole('USER')")
    public ResponseEntity<ApiResponse<QuotationDto>> rejectQuotation(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable Long id,
            @Valid @RequestBody RejectQuotationRequest req) {

        QuotationDto dto = quotationService.rejectQuotation(
                id, principal.getUserId(), req);
        return ResponseEntity.ok(ApiResponse.success("Quotation rejected", dto));
    }

    // ── GET /api/quotations/request/{requestId} (BEFORE /{id}) ──────────────

    @GetMapping("/request/{requestId}")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<ApiResponse<QuotationDto>> getQuotationByRequest(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable Long requestId) {

        QuotationDto dto = quotationService.getQuotationByRequest(
                requestId, principal.getUserId());
        return ResponseEntity.ok(ApiResponse.success(dto));
    }

    // ── GET /api/quotations/{id} ─────────────────────────────────────────────

    @GetMapping("/{id}")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<ApiResponse<QuotationDto>> getQuotation(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable Long id) {

        QuotationDto dto = quotationService.getQuotation(
                id, principal.getUserId(), principal.getRole().name());
        return ResponseEntity.ok(ApiResponse.success(dto));
    }
}
