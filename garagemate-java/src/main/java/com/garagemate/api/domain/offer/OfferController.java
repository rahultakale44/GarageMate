package com.garagemate.api.domain.offer;

import com.garagemate.api.common.ApiResponse;
import com.garagemate.api.domain.offer.dto.*;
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
 * Offer endpoints — mirrors Node.js offerRoutes.ts exactly.
 *
 * USER routes:
 *   GET  /api/offers/request/{requestId}   (also ADMIN)
 *   POST /api/offers/{offerId}/accept
 *
 * GARAGE_OWNER routes:
 *   POST /api/offers/request/{requestId}
 *   GET  /api/offers/my-offers
 *   POST /api/offers/{offerId}/withdraw
 *
 * Path notes: /request/{requestId} and /my-offers are literal segments —
 * Spring MVC matches them before /{offerId}/... patterns.
 */
@RestController
@RequestMapping("/api/offers")
@RequiredArgsConstructor
public class OfferController {

    private final OfferService offerService;

    // ── GARAGE_OWNER: submit offer ───────────────────────────────────────────

    @PostMapping("/request/{requestId}")
    @PreAuthorize("hasRole('GARAGE_OWNER')")
    public ResponseEntity<ApiResponse<OfferDto>> submitOffer(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable Long requestId,
            @Valid @RequestBody CreateOfferRequest req) {

        OfferDto dto = offerService.submitOffer(requestId, principal.getUserId(), req);
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.success("Offer submitted successfully", dto));
    }

    // ── USER + ADMIN: get offers for a request ────────────────────────────────

    @GetMapping("/request/{requestId}")
    @PreAuthorize("hasRole('USER') or hasRole('ADMIN')")
    public ResponseEntity<ApiResponse<List<OfferDto>>> getOffersForRequest(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable Long requestId) {

        List<OfferDto> dtos = offerService.getOffersForRequest(
                requestId, principal.getUserId(), principal.getRole().name());
        return ResponseEntity.ok(ApiResponse.success(dtos));
    }

    // ── USER: accept offer ────────────────────────────────────────────────────

    @PostMapping("/{offerId}/accept")
    @PreAuthorize("hasRole('USER')")
    public ResponseEntity<ApiResponse<AcceptOfferResponse>> acceptOffer(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable Long offerId) {

        AcceptOfferResponse data = offerService.acceptOffer(
                offerId, principal.getUserId());
        return ResponseEntity.ok(ApiResponse.success("Offer accepted successfully", data));
    }

    // ── GARAGE_OWNER: my offers ───────────────────────────────────────────────

    @GetMapping("/my-offers")
    @PreAuthorize("hasRole('GARAGE_OWNER')")
    public ResponseEntity<ApiResponse<List<OfferDto>>> getMyOffers(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestParam(required = false) String status) {

        List<OfferDto> dtos = offerService.getMyOffers(principal.getUserId(), status);
        return ResponseEntity.ok(ApiResponse.success(dtos));
    }

    // ── GARAGE_OWNER: withdraw offer ─────────────────────────────────────────

    @PostMapping("/{offerId}/withdraw")
    @PreAuthorize("hasRole('GARAGE_OWNER')")
    public ResponseEntity<ApiResponse<OfferDto>> withdrawOffer(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable Long offerId) {

        OfferDto dto = offerService.withdrawOffer(offerId, principal.getUserId());
        return ResponseEntity.ok(ApiResponse.success("Offer withdrawn successfully", dto));
    }
}
