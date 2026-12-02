package com.garagemate.api.domain.quotation;

import jakarta.persistence.*;
import lombok.*;

import java.math.BigDecimal;

/**
 * QuotationPart — mirrors original: { name, quantity, price }
 */
@Entity
@Table(name = "quotation_parts")
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class QuotationPart {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "quotation_id", nullable = false)
    private Quotation quotation;

    @Column(nullable = false, length = 200)
    private String name;

    @Column(nullable = false)
    private Integer quantity;

    @Column(nullable = false, precision = 10, scale = 2)
    private BigDecimal price;
}
