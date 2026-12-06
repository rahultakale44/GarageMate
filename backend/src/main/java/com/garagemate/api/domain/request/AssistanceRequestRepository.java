package com.garagemate.api.domain.request;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface AssistanceRequestRepository extends JpaRepository<AssistanceRequest, Long> {

    // User's own requests
    List<AssistanceRequest> findByUserIdOrderByCreatedAtDesc(Long userId);
    List<AssistanceRequest> findByUserIdAndStatusOrderByCreatedAtDesc(Long userId, RequestStatus status);
    Optional<AssistanceRequest> findByIdAndUserId(Long id, Long userId);
    Optional<AssistanceRequest> findByIdAndGarageId(Long id, Long garageId);

    // Garage's directly-assigned requests (GARAGE_SELECTED and beyond)
    @Query("""
            SELECT r FROM AssistanceRequest r
            WHERE r.garage.id = :garageId
              AND r.status IN :statuses
            ORDER BY r.createdAt DESC
            """)
    List<AssistanceRequest> findByGarageIdAndStatusIn(
            @Param("garageId") Long garageId,
            @Param("statuses") List<RequestStatus> statuses
    );

    // Broadcast requests within garage's service radius (using nearby garage IDs)
    @Query("""
            SELECT r FROM AssistanceRequest r
            WHERE r.garage IS NULL
              AND r.status IN :statuses
            ORDER BY r.createdAt DESC
            """)
    List<AssistanceRequest> findBroadcastRequests(@Param("statuses") List<RequestStatus> statuses);

    /**
     * Geo-filtered garage request feed — MySQL Haversine equivalent of the
     * original MongoDB query:
     *
     *   filters.$or = [
     *     { status: {$in: ownedStatuses}, garageId: garage._id },
     *     { status: {$in: broadcastStatuses} },
     *   ];
     *   filters.location = { $near: { $geometry: garage.location,
     *                                 $maxDistance: garage.serviceRadius * 1000 } };
     *   .sort({ createdAt: -1 })
     *
     * Key semantics preserved from the original (requestController.ts,
     * "Find requests within service radius" block):
     *   - The geo-filter applies to BOTH branches of the $or — direct-assigned
     *     requests must also be within the garage's serviceRadius.
     *   - Radius = serviceRadius km (garage.serviceRadius × 1000 meters).
     *   - Final ordering: createdAt DESC (the $near distance sort is
     *     overridden by the explicit .sort in the original).
     *   - No pagination in the original — all matching rows are returned.
     *
     * Returns request IDs only (first column) — the service batch-fetches
     * entities via findAllByIdIn and restores createdAt DESC ordering,
     * avoiding N+1 queries and the column-count brittleness of SELECT r.*.
     *
     * Coordinate convention (matches both original models):
     *   requests.latitude / requests.longitude  — DECIMAL columns
     *   :garageLat / :garageLng                 — garage's Y / X axis
     *
     * ACOS argument is clamped with GREATEST/LEAST to prevent domain errors
     * from floating-point drift (same technique as GarageRepository).
     */
    @Query(value = """
            SELECT r.id
            FROM assistance_requests r
            WHERE (
                    ( r.status IN :directStatuses AND r.garage_id = :garageId )
                 OR ( r.status IN :broadcastStatuses )
                  )
              AND ( 6371 * ACOS(GREATEST(-1.0, LEAST(1.0,
                       COS(RADIANS(:garageLat)) * COS(RADIANS(r.latitude))
                       * COS(RADIANS(r.longitude) - RADIANS(:garageLng))
                       + SIN(RADIANS(:garageLat)) * SIN(RADIANS(r.latitude))
                   )))) <= :radiusKm
            ORDER BY r.created_at DESC
            """, nativeQuery = true)
    List<Long> findGarageFeedIds(
            @Param("garageId")         Long   garageId,
            @Param("garageLat")        double garageLat,
            @Param("garageLng")        double garageLng,
            @Param("radiusKm")         double radiusKm,
            @Param("directStatuses")   List<String> directStatuses,
            @Param("broadcastStatuses") List<String> broadcastStatuses
    );

    /**
     * Batch-fetch requests by IDs — used after findGarageFeedIds to avoid N+1.
     */
    @Query("SELECT r FROM AssistanceRequest r WHERE r.id IN :ids")
    List<AssistanceRequest> findAllByIdIn(@Param("ids") List<Long> ids);

    // Admin
    Page<AssistanceRequest> findAllByOrderByCreatedAtDesc(Pageable pageable);
    Page<AssistanceRequest> findByStatusOrderByCreatedAtDesc(RequestStatus status, Pageable pageable);

    // Counts
    long countByStatus(RequestStatus status);
    long countByStatusIn(List<RequestStatus> statuses);

    // Payment check
    boolean existsByIdAndUserId(Long id, Long userId);
}
