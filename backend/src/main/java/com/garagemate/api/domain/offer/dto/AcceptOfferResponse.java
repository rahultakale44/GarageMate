package com.garagemate.api.domain.offer.dto;

import lombok.Builder;
import lombok.Getter;

/**
 * POST /api/offers/{offerId}/accept — response body:
 *   { offer, request }
 *
 * Mirrors the original Node.js acceptOffer response:
 *   data: { offer, request }
 */
@Getter
@Builder
public class AcceptOfferResponse {
    private final OfferDto offer;
    private final com.garagemate.api.domain.request.dto.RequestDto request;
}
