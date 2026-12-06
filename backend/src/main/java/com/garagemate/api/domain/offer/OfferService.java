package com.garagemate.api.domain.offer;

import com.garagemate.api.domain.garage.Garage;
import com.garagemate.api.domain.garage.GarageRepository;
import com.garagemate.api.domain.garage.VerificationStatus;
import com.garagemate.api.domain.notification.NotificationService;
import com.garagemate.api.domain.notification.NotificationType;
import com.garagemate.api.domain.offer.dto.*;
import com.garagemate.api.domain.request.AssistanceRequest;
import com.garagemate.api.domain.request.AssistanceRequestRepository;
import com.garagemate.api.domain.request.RequestStatus;
import com.garagemate.api.domain.request.dto.RequestDto;
import com.garagemate.api.domain.user.UserRole;
import com.garagemate.api.exception.ApiException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;

/**
 * OfferService — mirrors Node.js offerController.ts exactly.
 *
 * Endpoints:
 *   POST /api/offers/request/{requestId}        → submitOffer     (GARAGE_OWNER)
 *   GET  /api/offers/request/{requestId}        → getOffersForRequest (USER, ADMIN)
 *   POST /api/offers/{offerId}/accept           → acceptOffer     (USER)
 *   GET  /api/offers/my-offers                  → getMyOffers     (GARAGE_OWNER)
 *   POST /api/offers/{offerId}/withdraw          → withdrawOffer   (GARAGE_OWNER)
 *
 * Business rules preserved from original:
 * 1. submitOffer: garage APPROVED + isAvailable; request in BROADCASTED/OFFERS_RECEIVED;
 *    one offer per garage per request (400 duplicate); expiry +24h;
 *    first offer moves BROADCASTED → OFFERS_RECEIVED.
 * 2. acceptOffer: atomic — accept chosen offer, reject all other PENDING offers,
 *    request.garageId = offer.garage, status → GARAGE_SELECTED.
 * 3. withdrawOffer: only PENDING offers of the caller's own garage.
 * 4. Expiry handled inline (accept/list) + hourly scheduler.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class OfferService {

    private final GarageOfferRepository         offerRepository;
    private final AssistanceRequestRepository   requestRepository;
    private final GarageRepository              garageRepository;
    private final NotificationService           notificationService;

    private static final List<RequestStatus> OFFER_ELIGIBLE_STATUSES =
            List.of(RequestStatus.BROADCASTED, RequestStatus.OFFERS_RECEIVED);

    // ── POST /api/offers/request/{requestId} ──────────────────────────────────

    @Transactional
    public OfferDto submitOffer(Long requestId, Long ownerId, CreateOfferRequest req) {
        Garage garage = garageRepository.findByOwnerId(ownerId)
                .orElseThrow(() -> ApiException.notFound("Garage not found"));

        if (garage.getVerificationStatus() != VerificationStatus.APPROVED) {
            throw ApiException.forbidden("Garage must be approved to submit offers");
        }
        if (!garage.isAvailable()) {
            throw ApiException.forbidden("Garage is currently unavailable");
        }

        AssistanceRequest request = requestRepository.findById(requestId)
                .orElseThrow(() -> ApiException.notFound("Request not found"));

        if (!OFFER_ELIGIBLE_STATUSES.contains(request.getStatus())) {
            throw ApiException.badRequest("This request is not accepting offers");
        }

        if (offerRepository.existsByRequestIdAndGarageId(requestId, garage.getId())) {
            throw ApiException.badRequest(
                    "You have already submitted an offer for this request");
        }

        // Expiry: 24 hours from now (mirrors expiresAt.setHours(+24))
        LocalDateTime expiresAt = LocalDateTime.now().plusHours(24);

        GarageOffer offer = GarageOffer.builder()
                .request(request)
                .garage(garage)
                .estimatedArrivalMinutes(req.estimatedArrivalMinutes())
                .visitFee(req.visitFee())
                .message(req.message())
                .status(OfferStatus.PENDING)
                .expiresAt(expiresAt)
                .build();

        GarageOffer saved = offerRepository.save(offer);

        // First offer moves BROADCASTED → OFFERS_RECEIVED
        if (request.getStatus() == RequestStatus.BROADCASTED) {
            request.addStatusHistory(RequestStatus.OFFERS_RECEIVED, ownerId,
                    "First offer received");
            requestRepository.save(request);
        }

        // Notify request owner (mirrors: createNotification OFFER_RECEIVED)
        notificationService.createNotification(
                request.getUser().getId(), UserRole.USER,
                NotificationType.OFFER_RECEIVED,
                "New Offer Received",
                garage.getName() + " has submitted an offer for your request",
                "/user/requests/" + requestId);

        // Ensure garage details are on the returned DTO
        GarageOffer managed = offerRepository.findById(saved.getId()).orElseThrow();
        log.info("Offer submitted id={} garageId={} requestId={}",
                managed.getId(), garage.getId(), requestId);
        return OfferDto.from(managed, true);
    }

    // ── GET /api/offers/request/{requestId} ────────────────────────────────────

    /**
     * USER or ADMIN. Request ownership enforced (403).
     * Inline expiry runs first — mirrors checkAndExpireRequestOffers.
     */
    @Transactional
    public List<OfferDto> getOffersForRequest(Long requestId, Long principalId, String role) {
        AssistanceRequest request = requestRepository.findById(requestId)
                .orElseThrow(() -> ApiException.notFound("Request not found"));

        boolean isOwner = request.getUser().getId().equals(principalId);
        boolean isAdmin = "ADMIN".equals(role);
        if (!isOwner && !isAdmin) {
            throw ApiException.forbidden("Access denied");
        }

        // Inline expiry for this request's stale offers
        offerRepository.expireRequestOffers(requestId, LocalDateTime.now());

        return offerRepository.findByRequestIdOrderByCreatedAtDesc(requestId)
                .stream()
                .map(o -> OfferDto.from(o, true))
                .toList();
    }

    // ── POST /api/offers/{offerId}/accept ─────────────────────────────────────

    /**
     * Atomic acceptance:
     *   1. Inline-expire stale offers, reload
     *   2. Chosen offer must be PENDING and not expired
     *   3. Request ownership (403) + status ∈ {BROADCASTED, OFFERS_RECEIVED}
     *   4. Accept chosen offer (ACCEPTED + acceptedAt)
     *   5. Reject all other PENDING offers (REJECTED + rejectedAt)
     *   6. request.garage = offer.garage, status → GARAGE_SELECTED
     * All within one transaction — no inconsistent Offer/Request state.
     */
    @Transactional
    public AcceptOfferResponse acceptOffer(Long offerId, Long userId) {
        GarageOffer offer = offerRepository.findById(offerId)
                .orElseThrow(() -> ApiException.notFound("Offer not found"));

        // Inline-expire stale offers for this request, then reload
        offerRepository.expireRequestOffers(offer.getRequest().getId(), LocalDateTime.now());
        offer = offerRepository.findById(offerId).orElseThrow();

        if (offer.getStatus() != OfferStatus.PENDING) {
            throw ApiException.badRequest("This offer is no longer available");
        }
        if (LocalDateTime.now().isAfter(offer.getExpiresAt())) {
            offer.setStatus(OfferStatus.EXPIRED);
            offerRepository.save(offer);
            throw ApiException.badRequest("This offer has expired");
        }

        AssistanceRequest request = requestRepository
                .findById(offer.getRequest().getId())
                .orElseThrow(() -> ApiException.notFound("Request not found"));

        if (!request.getUser().getId().equals(userId)) {
            throw ApiException.forbidden("Access denied");
        }
        if (!OFFER_ELIGIBLE_STATUSES.contains(request.getStatus())) {
            throw ApiException.badRequest("This request is no longer accepting offers");
        }

        // Accept chosen offer
        offer.setStatus(OfferStatus.ACCEPTED);
        offer.setAcceptedAt(LocalDateTime.now());
        offerRepository.save(offer);

        // Reject all other PENDING offers for this request
        List<GarageOffer> others = offerRepository.findByRequestIdAndStatusAndIdNot(
                request.getId(), OfferStatus.PENDING, offerId);
        for (GarageOffer other : others) {
            other.setStatus(OfferStatus.REJECTED);
            other.setRejectedAt(LocalDateTime.now());
        }
        offerRepository.saveAll(others);

        // Update request: garage + GARAGE_SELECTED
        String garageName = offer.getGarage() != null ? offer.getGarage().getName() : null;
        request.setGarage(offer.getGarage());
        request.addStatusHistory(RequestStatus.GARAGE_SELECTED, userId,
                "User selected offer from " + garageName);
        AssistanceRequest savedRequest = requestRepository.save(request);

        log.info("Offer {} accepted; request {} → GARAGE_SELECTED (garage {})",
                offerId, request.getId(),
                offer.getGarage() != null ? offer.getGarage().getId() : null);

        // Notify selected garage owner (mirrors: createNotification OFFER_ACCEPTED)
        if (offer.getGarage() != null && offer.getGarage().getOwner() != null) {
            notificationService.createNotification(
                    offer.getGarage().getOwner().getId(), UserRole.GARAGE_OWNER,
                    NotificationType.OFFER_ACCEPTED,
                    "Your Offer Was Accepted",
                    "User has accepted your offer. Please assign a mechanic.",
                    "/garage/requests/" + request.getId());
        }

        // Reload offer with managed entities for DTO
        GarageOffer managed = offerRepository.findById(offerId).orElseThrow();

        return AcceptOfferResponse.builder()
                .offer(OfferDto.from(managed, true))
                .request(RequestDto.from(savedRequest))
                .build();
    }

    // ── POST /api/offers/{offerId}/withdraw ──────────────────────────────────

    @Transactional
    public OfferDto withdrawOffer(Long offerId, Long ownerId) {
        Garage garage = garageRepository.findByOwnerId(ownerId)
                .orElseThrow(() -> ApiException.notFound("Garage not found"));

        GarageOffer offer = offerRepository.findByIdAndGarageId(offerId, garage.getId())
                .orElseThrow(() -> ApiException.notFound("Offer not found"));

        if (offer.getStatus() != OfferStatus.PENDING) {
            throw ApiException.badRequest("Only pending offers can be withdrawn");
        }

        offer.setStatus(OfferStatus.WITHDRAWN);
        offer.setWithdrawnAt(LocalDateTime.now());
        GarageOffer saved = offerRepository.save(offer);

        log.info("Offer {} withdrawn by garageId={}", offerId, garage.getId());
        return OfferDto.from(saved, false);
    }

    // ── GET /api/offers/my-offers ─────────────────────────────────────────────

    /**
     * Garage owner's own offers, optional ?status= filter,
     * populated with the full request, newest first.
     */
    @Transactional(readOnly = true)
    public List<OfferDto> getMyOffers(Long ownerId, String statusFilter) {
        Garage garage = garageRepository.findByOwnerId(ownerId)
                .orElseThrow(() -> ApiException.notFound("Garage not found"));

        List<GarageOffer> offers;
        if (statusFilter != null && !statusFilter.isBlank()) {
            OfferStatus status = parseOfferStatus(statusFilter);
            offers = offerRepository.findByGarageIdAndStatusOrderByCreatedAtDesc(
                    garage.getId(), status);
        } else {
            offers = offerRepository.findByGarageIdOrderByCreatedAtDesc(garage.getId());
        }

        return offers.stream().map(OfferDto::fromWithRequest).toList();
    }

    // ── Helpers ───────────────────────────────────────────────────────────────

    private OfferStatus parseOfferStatus(String s) {
        try {
            return OfferStatus.valueOf(s.trim().toUpperCase());
        } catch (IllegalArgumentException e) {
            throw ApiException.badRequest("Invalid status: " + s);
        }
    }
}
