package com.garagemate.api.domain.review;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface ReviewRepository extends JpaRepository<Review, Long> {

    /** Public garage reviews — visible (isHidden=false), newest first */
    List<Review> findByGarageIdAndIsHiddenFalseOrderByCreatedAtDesc(Long garageId);

    /** User's own reviews, newest first */
    List<Review> findByUserIdOrderByCreatedAtDesc(Long userId);

    /** Duplicate prevention: one review per request */
    boolean existsByRequestId(Long requestId);

    /** Garage ownership check for respond/admin operations */
    Optional<Review> findByIdAndGarageId(Long id, Long garageId);

    /** Owner's own review for delete */
    Optional<Review> findByIdAndUserId(Long id, Long userId);

    /** Recalculate garage average — only visible reviews count */
    @Query("SELECT r FROM Review r WHERE r.garage.id = :garageId AND r.isHidden = false")
    List<Review> findVisibleByGarageId(@Param("garageId") Long garageId);
}
