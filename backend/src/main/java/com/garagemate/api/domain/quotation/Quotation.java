package com.garagemate.api.domain.quotation;

import com.garagemate.api.domain.garage.Garage;
import com.garagemate.api.domain.request.AssistanceRequest;
import com.garagemate.api.domain.user.User;
import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * Quotation — mirrors the original Mongoose Quotation schema exactly.
 *
 * Fields (all from original):
 *   requestId (FK), garageId (FK), userId (customer FK)
 *   inspectionNotes (required), labourCharge, visitingCharge
 *   parts: [{name, quantity, price}]
 *   tax, discount, totalAmount (server-calculated)
 *   estimatedRepairTime (String), terms, validUntil
 *   status (DRAFT/SENT/APPROVED/REJECTED/EXPIRED)
 *   approvedAt, rejectedAt, rejectionReason
 *
 * Total is ALWAYS calculated server-side:
 *   totalAmount = labourCharge + visitingCharge + sum(parts) + tax - discount
 */
@Entity
@Table(name = "quotations", indexes = {
        @Index(name = "idx_quotation_request_id", columnList = "request_id"),
        @Index(name = "idx_quotation_garage_id", columnList = "garage_id"),
        @Index(name = "idx_quotation_user_id", columnList = "user_id"),
        @Index(name = "idx_quotation_status", columnList = "status")
})
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class Quotation {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "request_id", nullable = false)
    private AssistanceRequest request;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "garage_id", nullable = false)
    private Garage garage;

    /** Customer who owns the parent request — from request.userId */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "user_id", nullable = false)
    private User user;

    @Column(name = "inspection_notes", nullable = false, columnDefinition = "TEXT")
    private String inspectionNotes;

    @Column(name = "labour_charge", nullable = false, precision = 10, scale = 2)
    private BigDecimal labourCharge;

    @Column(name = "visiting_charge", nullable = false, precision = 10, scale = 2)
    private BigDecimal visitingCharge;

    @OneToMany(mappedBy = "quotation", cascade = CascadeType.ALL, orphanRemoval = true,
               fetch = FetchType.LAZY)
    @Builder.Default
    private List<QuotationPart> parts = new ArrayList<>();

    @Column(nullable = false, precision = 10, scale = 2)
    private BigDecimal tax = BigDecimal.ZERO;

    @Column(nullable = false, precision = 10, scale = 2)
    private BigDecimal discount = BigDecimal.ZERO;

    /** Server-calculated total: labour + visiting + parts + tax - discount */
    @Column(name = "total_amount", nullable = false, precision = 10, scale = 2)
    private BigDecimal totalAmount;

    @Column(name = "estimated_repair_time", nullable = false, length = 100)
    private String estimatedRepairTime;

    @Column(length = 2000)
    private String terms;

    @Column(name = "valid_until", nullable = false)
    private LocalDateTime validUntil;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private QuotationStatus status = QuotationStatus.DRAFT;

    @Column(name = "approved_at")
    private LocalDateTime approvedAt;

    @Column(name = "rejected_at")
    private LocalDateTime rejectedAt;

    @Column(name = "rejection_reason", length = 2000)
    private String rejectionReason;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at")
    private LocalDateTime updatedAt;

    /**
     * Recalculates and sets totalAmount from component fields.
     * Server-side only — never trusts a frontend total.
     */
    public void recalculateTotal() {
        BigDecimal partsTotal = parts.stream()
                .map(p -> p.getPrice().multiply(BigDecimal.valueOf(p.getQuantity())))
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal subtotal = labourCharge.add(visitingCharge).add(partsTotal);
        this.totalAmount = subtotal.add(tax).subtract(discount);
    }
}
