package com.garagemate.api.domain.quotation;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface QuotationRepository extends JpaRepository<Quotation, Long> {

    /** All quotations for a request */
    List<Quotation> findByRequestId(Long requestId);

    /** Latest quotation for a request — mirrors .sort({ createdAt: -1 }).limit(1) */
    Optional<Quotation> findFirstByRequestIdOrderByCreatedAtDesc(Long requestId);

    /** For a garage's request (ownership check on create) */
    Optional<Quotation> findByRequestIdAndGarageId(Long requestId, Long garageId);

    /** By ID + customer (approve/reject ownership) */
    Optional<Quotation> findByIdAndUserId(Long id, Long userId);

    /** By ID + garage (send/update ownership) */
    Optional<Quotation> findByIdAndGarageId(Long id, Long garageId);

    /** Duplicate prevention: check if quotation already exists for request+garage */
    boolean existsByRequestIdAndGarageId(Long requestId, Long garageId);

    /** For final payment: approved quotation for a request */
    Optional<Quotation> findFirstByRequestIdAndStatusOrderByCreatedAtDesc(
            Long requestId, QuotationStatus status);

    /** Garage's quotations by status */
    List<Quotation> findByGarageIdAndStatus(Long garageId, QuotationStatus status);
}
