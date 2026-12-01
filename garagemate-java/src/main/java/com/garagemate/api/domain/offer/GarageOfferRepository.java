package com.garagemate.api.domain.offer;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

@Repository
public interface GarageOfferRepository extends JpaRepository<GarageOffer, Long> {

    /** Offers for a request, newest first — mirrors .sort({ createdAt: -1 }) */
    List<GarageOffer> findByRequestIdOrderByCreatedAtDesc(Long requestId);

    /** Oldest first (kept for compatibility) */
    List<GarageOffer> findByRequestIdOrderByCreatedAtAsc(Long requestId);

    /** Garage's own offers, newest first */
    List<GarageOffer> findByGarageIdOrderByCreatedAtDesc(Long garageId);

    /** Garage's own offers filtered by status, newest first — mirrors getMyOffers */
    List<GarageOffer> findByGarageIdAndStatusOrderByCreatedAtDesc(Long garageId, OfferStatus status);

    /** One offer per garage per request (enforced by UK request_id+garage_id) */
    Optional<GarageOffer> findByRequestIdAndGarageId(Long requestId, Long garageId);

    boolean existsByRequestIdAndGarageId(Long requestId, Long garageId);

    /** Offer owned by a specific garage — withdraw ownership check */
    Optional<GarageOffer> findByIdAndGarageId(Long id, Long garageId);

    /** Other PENDING offers for the same request (excluding the accepted one) */
    List<GarageOffer> findByRequestIdAndStatusAndIdNot(
            Long requestId, OfferStatus status, Long excludeOfferId);

    /** All PENDING offers whose expiry has passed — used by expireOldOffers */
    List<GarageOffer> findByStatusAndExpiresAtLessThanEqual(
            OfferStatus status, LocalDateTime now);

    /** Bulk-expire all PENDING offers past expiry (hourly job) */
    @Modifying
    @Query("UPDATE GarageOffer o SET o.status = 'EXPIRED' " +
           "WHERE o.status = 'PENDING' AND o.expiresAt <= :now")
    int expireOffers(@Param("now") LocalDateTime now);

    /** Inline expiry for one request's offers — checkAndExpireRequestOffers */
    @Modifying
    @Query("UPDATE GarageOffer o SET o.status = 'EXPIRED' " +
           "WHERE o.request.id = :requestId AND o.status = 'PENDING' AND o.expiresAt <= :now")
    int expireRequestOffers(@Param("requestId") Long requestId,
                            @Param("now") LocalDateTime now);

    /** Requests that still have PENDING or ACCEPTED offers (expiry cascade check) */
    @Query("SELECT DISTINCT o.request.id FROM GarageOffer o " +
           "WHERE o.request.id IN :requestIds AND o.status IN ('PENDING','ACCEPTED')")
    List<Long> findRequestIdsWithActiveOffers(@Param("requestIds") List<Long> requestIds);
}
