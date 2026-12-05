package com.garagemate.api.domain.complaint.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.garagemate.api.domain.complaint.Complaint;
import com.garagemate.api.domain.complaint.ComplaintStatus;
import lombok.Builder;
import lombok.Getter;

import java.time.LocalDateTime;

/**
 * Complaint response DTO.
 *
 * Mirrors original Mongoose populate() shapes:
 *   getComplaint:   userId → {name, email, phone}, requestId → full, garageId → full,
 *                   resolvedBy → {name}
 *   getMyComplaints: requestId → {issueCategory, address}, garageId → {name}
 *   createComplaint: plain (no population)
 */
@Getter
@Builder
@JsonInclude(JsonInclude.Include.NON_NULL)
public class ComplaintDto {

    private final String _id;
    private final UserRef userId;
    private final RequestRef requestId;
    private final GarageRef garageId;
    private final String category;
    private final String description;
    private final ComplaintStatus status;
    private final String adminNotes;
    private final String resolution;
    private final UserRef resolvedBy;
    private final LocalDateTime resolvedAt;
    private final LocalDateTime createdAt;
    private final LocalDateTime updatedAt;

    @Getter @Builder @JsonInclude(JsonInclude.Include.NON_NULL)
    public static class UserRef {
        private final String _id;
        private final String name;
        private final String email;
        private final String phone;
    }

    @Getter @Builder @JsonInclude(JsonInclude.Include.NON_NULL)
    public static class RequestRef {
        private final String _id;
        private final String issueCategory;
        private final String address;
    }

    @Getter @Builder @JsonInclude(JsonInclude.Include.NON_NULL)
    public static class GarageRef {
        private final String _id;
        private final String name;
    }

    /** Plain — no nested population (createComplaint) */
    public static ComplaintDto from(Complaint c) {
        return build(c,
                c.getUser() != null
                        ? UserRef.builder()._id(c.getUser().getId().toString()).build()
                        : null,
                c.getRequest() != null
                        ? RequestRef.builder()._id(c.getRequest().getId().toString()).build()
                        : null,
                c.getGarage() != null
                        ? GarageRef.builder()._id(c.getGarage().getId().toString()).build()
                        : null,
                null);
    }

    /** For getMyComplaints — requestId {issueCategory, address}, garageId {name} */
    public static ComplaintDto fromWithRefs(Complaint c) {
        RequestRef reqRef = c.getRequest() != null
                ? RequestRef.builder()
                    ._id(c.getRequest().getId().toString())
                    .issueCategory(c.getRequest().getIssueCategory() != null
                            ? c.getRequest().getIssueCategory().name() : null)
                    .address(c.getRequest().getAddress())
                    .build()
                : null;
        GarageRef garageRef = c.getGarage() != null
                ? GarageRef.builder()
                    ._id(c.getGarage().getId().toString())
                    .name(c.getGarage().getName())
                    .build()
                : null;
        UserRef userRef = c.getUser() != null
                ? UserRef.builder()._id(c.getUser().getId().toString()).build()
                : null;
        return build(c, userRef, reqRef, garageRef, null);
    }

    /**
     * For getComplaint — full populate:
     *   userId {name, email, phone}, requestId (full), garageId (full),
     *   resolvedBy {name}
     */
    public static ComplaintDto fromFull(Complaint c) {
        UserRef userRef = c.getUser() != null
                ? UserRef.builder()
                    ._id(c.getUser().getId().toString())
                    .name(c.getUser().getName())
                    .email(c.getUser().getEmail())
                    .phone(c.getUser().getMobile())
                    .build()
                : null;
        RequestRef reqRef = c.getRequest() != null
                ? RequestRef.builder()
                    ._id(c.getRequest().getId().toString())
                    .issueCategory(c.getRequest().getIssueCategory() != null
                            ? c.getRequest().getIssueCategory().name() : null)
                    .address(c.getRequest().getAddress())
                    .build()
                : null;
        GarageRef garageRef = c.getGarage() != null
                ? GarageRef.builder()
                    ._id(c.getGarage().getId().toString())
                    .name(c.getGarage().getName())
                    .build()
                : null;
        UserRef resolvedByRef = c.getResolvedBy() != null
                ? UserRef.builder()
                    ._id(c.getResolvedBy().getId().toString())
                    .name(c.getResolvedBy().getName())
                    .build()
                : null;
        return build(c, userRef, reqRef, garageRef, resolvedByRef);
    }

    private static ComplaintDto build(Complaint c,
                                      UserRef userRef, RequestRef reqRef,
                                      GarageRef garageRef, UserRef resolvedByRef) {
        return ComplaintDto.builder()
                ._id(c.getId().toString())
                .userId(userRef)
                .requestId(reqRef)
                .garageId(garageRef)
                .category(c.getCategory())
                .description(c.getDescription())
                .status(c.getStatus())
                .adminNotes(c.getAdminNotes())
                .resolution(c.getResolution())
                .resolvedBy(resolvedByRef)
                .resolvedAt(c.getResolvedAt())
                .createdAt(c.getCreatedAt())
                .updatedAt(c.getUpdatedAt())
                .build();
    }
}
