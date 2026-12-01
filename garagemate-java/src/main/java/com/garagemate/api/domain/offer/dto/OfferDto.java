package com.garagemate.api.domain.offer.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.garagemate.api.domain.garage.Garage;
import com.garagemate.api.domain.offer.GarageOffer;
import com.garagemate.api.domain.offer.OfferStatus;
import com.garagemate.api.domain.request.AssistanceRequest;
import com.garagemate.api.domain.request.dto.RequestDto;
import lombok.Builder;
import lombok.Getter;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * GarageOffer response DTO.
 *
 * Frontend contract (OffersDisplay.tsx):
 *   { _id, estimatedArrivalMinutes, visitFee, message?, status, createdAt,
 *     garageId: { _id, name, phone, address, rating, reviewCount, visitingCharge } }
 *
 * For my-offers the requestId is populated with the full request
 * (frontend reads offer.requestId._id or falls back to a string).
 * The full RequestDto is embedded when available.
 */
@Getter
@Builder(toBuilder = true)
@JsonInclude(JsonInclude.Include.NON_NULL)
public class OfferDto {

    private final String _id;
    private final String requestId;       // plain string form
    private final RequestDto request;    // populated form (my-offers)

    /** Populated garage — matches populate('garageId', 'name phone address
     *  rating reviewCount visitingCharge location services') */
    private final GarageRef garageId;

    private final Integer estimatedArrivalMinutes;
    private final BigDecimal visitFee;
    private final String message;
    private final OfferStatus status;
    private final LocalDateTime expiresAt;
    private final LocalDateTime acceptedAt;
    private final LocalDateTime rejectedAt;
    private final LocalDateTime withdrawnAt;
    private final LocalDateTime createdAt;
    private final LocalDateTime updatedAt;

    @Getter
    @Builder
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public static class GarageRef {
        private final String _id;
        private final String name;
        private final String phone;
        private final String address;
        private final BigDecimal rating;
        private final Integer reviewCount;
        private final BigDecimal visitingCharge;
        private final double[] locationCoordinates; // [longitude, latitude]
        private final java.util.List<String> services;
    }

    /** Full shape (offer with populated garage) — used in getOffersForRequest. */
    public static OfferDto from(GarageOffer o, boolean withGarageDetails) {
        GarageRef gRef = null;
        if (withGarageDetails && o.getGarage() != null) {
            Garage g = o.getGarage();
            gRef = GarageRef.builder()
                    ._id(g.getId().toString())
                    .name(g.getName())
                    .phone(g.getPhone())
                    .address(g.getAddress())
                    .rating(g.getRating())
                    .reviewCount(g.getReviewCount())
                    .visitingCharge(g.getVisitingCharge())
                    .locationCoordinates(new double[]{
                            g.getLongitude().doubleValue(),
                            g.getLatitude().doubleValue()
                    })
                    .services(g.getServices())
                    .build();
        } else if (o.getGarage() != null) {
            gRef = GarageRef.builder()
                    ._id(o.getGarage().getId().toString())
                    .build();
        }

        return OfferDto.builder()
                ._id(o.getId().toString())
                .requestId(o.getRequest() != null ? o.getRequest().getId().toString() : null)
                .garageId(gRef)
                .estimatedArrivalMinutes(o.getEstimatedArrivalMinutes())
                .visitFee(o.getVisitFee())
                .message(o.getMessage())
                .status(o.getStatus())
                .expiresAt(o.getExpiresAt())
                .acceptedAt(o.getAcceptedAt())
                .rejectedAt(o.getRejectedAt())
                .withdrawnAt(o.getWithdrawnAt())
                .createdAt(o.getCreatedAt())
                .updatedAt(o.getUpdatedAt())
                .build();
    }

    /** With populated request (my-offes). */
    public static OfferDto fromWithRequest(GarageOffer o) {
        OfferDto base = from(o, false);
        RequestDto reqDto = o.getRequest() != null ? RequestDto.from(o.getRequest()) : null;
        return base.toBuilder().request(reqDto).build();
    }
}
