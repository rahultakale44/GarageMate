package com.garagemate.api.domain.quotation;

/**
 * QuotationStatus — mirrors the original TypeScript enum exactly.
 * Lifecycle: DRAFT → SENT → APPROVED | REJECTED
 * Terminal: EXPIRED (never transitions further)
 */
public enum QuotationStatus {
    DRAFT, SENT, APPROVED, REJECTED, EXPIRED
}
