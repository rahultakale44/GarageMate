package com.garagemate.api.domain.review.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.garagemate.api.domain.review.Review;
import lombok.Builder;
import lombok.Getter;

import java.time.LocalDateTime;

/**
 * Review response DTO.
 * Mirrors original Mongoose populate shapes:
 *   userId → { _id, name, avatar }   (populated in getGarageReviews)
 *   garageId → { _id, name, address } (populated in getMyReviews)
 */
@Getter
@Builder
@JsonInclude(JsonInclude.Include.NON_NULL)
public class ReviewDto {

    private final String _id;
    private final UserRef userId;
    private final GarageRef garageId;
    private final String requestId;
    private final Integer rating;
    private final String reviewMessage;
    private final Integer serviceQuality;
    private final Integer responseTime;
    private final Integer priceFairness;
    private final String garageResponse;
    private final LocalDateTime garageResponseAt;
    private final boolean isHidden;
    private final LocalDateTime createdAt;
    private final LocalDateTime updatedAt;

    @Getter @Builder @JsonInclude(JsonInclude.Include.NON_NULL)
    public static class UserRef {
        private final String _id;
        private final String name;
        private final String avatar;
    }

    @Getter @Builder @JsonInclude(JsonInclude.Include.NON_NULL)
    public static class GarageRef {
        private final String _id;
        private final String name;
        private final String address;
    }

    /** For getGarageReviews — populate userId (name, avatar) */
    public static ReviewDto fromWithUser(Review r) {
        UserRef userRef = r.getUser() != null
                ? UserRef.builder()
                    ._id(r.getUser().getId().toString())
                    .name(r.getUser().getName())
                    .avatar(r.getUser().getAvatar())
                    .build()
                : null;
        return build(r, userRef, null);
    }

    /** For getMyReviews — populate garageId (name, address) */
    public static ReviewDto fromWithGarage(Review r) {
        GarageRef garageRef = r.getGarage() != null
                ? GarageRef.builder()
                    ._id(r.getGarage().getId().toString())
                    .name(r.getGarage().getName())
                    .address(r.getGarage().getAddress())
                    .build()
                : null;
        return build(r, null, garageRef);
    }

    /** Plain — no nested population (createReview, respondToReview, deleteReview) */
    public static ReviewDto from(Review r) {
        UserRef userRef = r.getUser() != null
                ? UserRef.builder()._id(r.getUser().getId().toString()).build()
                : null;
        GarageRef garageRef = r.getGarage() != null
                ? GarageRef.builder()._id(r.getGarage().getId().toString()).build()
                : null;
        return build(r, userRef, garageRef);
    }

    private static ReviewDto build(Review r, UserRef userRef, GarageRef garageRef) {
        return ReviewDto.builder()
                ._id(r.getId().toString())
                .userId(userRef)
                .garageId(garageRef)
                .requestId(r.getRequest() != null ? r.getRequest().getId().toString() : null)
                .rating(r.getRating())
                .reviewMessage(r.getReviewMessage())
                .serviceQuality(r.getServiceQuality())
                .responseTime(r.getResponseTime())
                .priceFairness(r.getPriceFairness())
                .garageResponse(r.getGarageResponse())
                .garageResponseAt(r.getGarageResponseAt())
                .isHidden(r.isHidden())
                .createdAt(r.getCreatedAt())
                .updatedAt(r.getUpdatedAt())
                .build();
    }
}
