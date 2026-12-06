package com.garagemate.api.domain.quotation.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.garagemate.api.domain.quotation.Quotation;
import com.garagemate.api.domain.quotation.QuotationPart;
import com.garagemate.api.domain.quotation.QuotationStatus;
import lombok.Builder;
import lombok.Getter;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

/**
 * Quotation response DTO — _id as String, nested garage ref.
 * Matches the original Mongoose populate() shape.
 */
@Getter
@Builder
@JsonInclude(JsonInclude.Include.NON_NULL)
public class QuotationDto {

    private final String _id;
    private final String requestId;    // plain string form
    private final String garageId;
    private final String userId;
    private final GarageRef garageIdRef;  // populated garage
    private final String inspectionNotes;
    private final BigDecimal labourCharge;
    private final BigDecimal visitingCharge;
    private final List<PartDto> parts;
    private final BigDecimal tax;
    private final BigDecimal discount;
    private final BigDecimal totalAmount;
    private final String estimatedRepairTime;
    private final String terms;
    private final LocalDateTime validUntil;
    private final QuotationStatus status;
    private final LocalDateTime approvedAt;
    private final LocalDateTime rejectedAt;
    private final String rejectionReason;
    private final LocalDateTime createdAt;
    private final LocalDateTime updatedAt;

    @Getter @Builder @JsonInclude(JsonInclude.Include.NON_NULL)
    public static class GarageRef {
        private final String _id;
        private final String name;
        private final String phone;
        private final String address;
    }

    @Getter @Builder @JsonInclude(JsonInclude.Include.NON_NULL)
    public static class PartDto {
        private final String name;
        private final Integer quantity;
        private final BigDecimal price;
    }

    public static QuotationDto from(Quotation q, boolean withGarage) {
        GarageRef gRef = null;
        if (withGarage && q.getGarage() != null) {
            gRef = GarageRef.builder()
                    ._id(q.getGarage().getId().toString())
                    .name(q.getGarage().getName())
                    .phone(q.getGarage().getPhone())
                    .address(q.getGarage().getAddress())
                    .build();
        }

        List<PartDto> partDtos = q.getParts().stream()
                .map(p -> PartDto.builder()
                        .name(p.getName())
                        .quantity(p.getQuantity())
                        .price(p.getPrice())
                        .build())
                .toList();

        return QuotationDto.builder()
                ._id(q.getId().toString())
                .requestId(q.getRequest() != null ? q.getRequest().getId().toString() : null)
                .garageId(q.getGarage() != null ? q.getGarage().getId().toString() : null)
                .userId(q.getUser() != null ? q.getUser().getId().toString() : null)
                .garageIdRef(gRef)
                .inspectionNotes(q.getInspectionNotes())
                .labourCharge(q.getLabourCharge())
                .visitingCharge(q.getVisitingCharge())
                .parts(partDtos)
                .tax(q.getTax())
                .discount(q.getDiscount())
                .totalAmount(q.getTotalAmount())
                .estimatedRepairTime(q.getEstimatedRepairTime())
                .terms(q.getTerms())
                .validUntil(q.getValidUntil())
                .status(q.getStatus())
                .approvedAt(q.getApprovedAt())
                .rejectedAt(q.getRejectedAt())
                .rejectionReason(q.getRejectionReason())
                .createdAt(q.getCreatedAt())
                .updatedAt(q.getUpdatedAt())
                .build();
    }
}
