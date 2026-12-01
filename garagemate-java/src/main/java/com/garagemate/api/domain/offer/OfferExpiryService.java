package com.garagemate.api.domain.offer;

import com.garagemate.api.domain.request.AssistanceRequest;
import com.garagemate.api.domain.request.AssistanceRequestRepository;
import com.garagemate.api.domain.request.RequestStatus;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;
import java.util.stream.Collectors;

/**
 * Offer expiry — mirrors Node.js utils/offerExpiry.ts.
 *
 * expireOldOffers (hourly cron):
 *   1. Mark all PENDING offers past expiresAt as EXPIRED.
 *   2. For each affected request: if no PENDING/ACCEPTED offers remain
 *      AND the request is BROADCASTED or OFFERS_RECEIVED, mark the
 *      request EXPIRED with note 'All offers expired without acceptance'.
 *
 * checkAndExpireRequestOffers is inlined in the repository
 * (expireRequestOffers) and invoked by OfferService before reads/accepts.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class OfferExpiryService {

    private final GarageOfferRepository       offerRepository;
    private final AssistanceRequestRepository requestRepository;

    /**
     * Hourly job — expires all stale PENDING offers and cascades
     * request expiry where no active offers remain.
     */
    @Transactional
    public int expireOldOffers() {
        LocalDateTime now = LocalDateTime.now();

        // Find affected requests BEFORE expiring (to group by request)
        List<GarageOffer> stale = offerRepository.findByStatusAndExpiresAtLessThanEqual(
                OfferStatus.PENDING, now);
        if (stale.isEmpty()) {
            return 0;
        }

        List<Long> requestIds = stale.stream()
                .map(o -> o.getRequest().getId())
                .distinct()
                .collect(Collectors.toList());

        // Bulk expire
        int expiredCount = offerRepository.expireOffers(now);

        // Cascade: requests with no active offers left
        List<Long> stillActive = offerRepository.findRequestIdsWithActiveOffers(requestIds);
        for (Long requestId : requestIds) {
            if (stillActive.contains(requestId)) continue;

            requestRepository.findById(requestId).ifPresent(request -> {
                if (request.getStatus() == RequestStatus.BROADCASTED
                        || request.getStatus() == RequestStatus.OFFERS_RECEIVED) {
                    request.addStatusHistory(RequestStatus.EXPIRED, null,
                            "All offers expired without acceptance");
                    requestRepository.save(request);
                    log.info("Request {} expired (all offers expired)", requestId);
                }
            });
        }

        log.info("Expired {} old offers across {} requests", expiredCount, requestIds.size());
        return expiredCount;
    }
}
