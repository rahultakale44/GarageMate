package com.garagemate.api.scheduling;

import com.garagemate.api.domain.subscription.Subscription;
import com.garagemate.api.domain.subscription.SubscriptionRepository;
import com.garagemate.api.domain.subscription.SubscriptionStatus;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;

/**
 * Daily subscription expiry job.
 *
 * Runs at 00:05 UTC every day (6-field Spring cron: s m h d M dow).
 * - Marks ACTIVE subscriptions whose expiresAt < now as EXPIRED.
 * - Marks ACTIVE subscriptions with cancelAtPeriodEnd=true whose expiresAt < now as CANCELLED.
 *
 * Both transitions are idempotent: findExpiredActive/findCancelAtPeriodEndExpired only
 * returns ACTIVE rows, so re-running produces no duplicates.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class SubscriptionExpiryScheduler {

    private final SubscriptionRepository subscriptionRepository;

    @Scheduled(cron = "0 5 0 * * *")  // 00:05:00 every day
    @Transactional
    public void runExpiryJob() {
        LocalDateTime now = LocalDateTime.now();
        int expiredCount   = 0;
        int cancelledCount = 0;

        try {
            // 1. cancelAtPeriodEnd=true + past period end → CANCELLED
            List<Subscription> toCancel =
                    subscriptionRepository.findCancelAtPeriodEndExpired(now);
            for (Subscription s : toCancel) {
                s.setStatus(SubscriptionStatus.CANCELLED);
                subscriptionRepository.save(s);
                cancelledCount++;
            }

            // 2. Remaining ACTIVE past period end → EXPIRED
            List<Subscription> toExpire = subscriptionRepository.findExpiredActive(now);
            for (Subscription s : toExpire) {
                // Skip ones we just set to CANCELLED above
                if (s.getStatus() != SubscriptionStatus.ACTIVE) continue;
                s.setStatus(SubscriptionStatus.EXPIRED);
                subscriptionRepository.save(s);
                expiredCount++;
            }

            if (expiredCount > 0 || cancelledCount > 0) {
                log.info("Subscription expiry job: {} expired, {} cancelled",
                        expiredCount, cancelledCount);
            }
        } catch (Exception e) {
            log.error("Subscription expiry job failed: {}", e.getMessage());
        }
    }
}
