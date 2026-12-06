package com.garagemate.api.scheduling;

import com.garagemate.api.domain.offer.OfferExpiryService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Hourly offer-expiry job — mirrors Node.js jobs/offerExpiryJob.ts
 * (cron '0 * * * *').
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class OfferExpiryScheduler {

    private final OfferExpiryService offerExpiryService;

    @Scheduled(cron = "0 0 * * * *")  // every hour at :00 (Spring needs 6 fields: s m h d M dow)
    public void runOfferExpiry() {
        try {
            int expired = offerExpiryService.expireOldOffers();
            if (expired > 0) {
                log.info("Offer expiry job completed: {} offers expired", expired);
            }
        } catch (Exception e) {
            log.error("Offer expiry job failed: {}", e.getMessage());
        }
    }
}
