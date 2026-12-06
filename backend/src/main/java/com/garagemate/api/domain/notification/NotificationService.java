package com.garagemate.api.domain.notification;

import com.garagemate.api.domain.notification.dto.NotificationDto;
import com.garagemate.api.domain.notification.dto.NotificationPageDto;
import com.garagemate.api.domain.user.User;
import com.garagemate.api.domain.user.UserRepository;
import com.garagemate.api.domain.user.UserRole;
import com.garagemate.api.exception.ApiException;
import com.garagemate.api.websocket.RealTimeEventService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * NotificationService — mirrors Node.js notificationService.ts.
 *
 * REST endpoints:
 *   GET  /api/notifications            → getNotifications (paginated)
 *   GET  /api/notifications/unread-count → getUnreadCount
 *   PATCH /api/notifications/:id/read  → markAsRead
 *   PATCH /api/notifications/read-all  → markAllAsRead
 *
 * Shared factory:
 *   createNotification(params) — called from Request/Offer services.
 *   Uses Propagation.REQUIRES_NEW so a notification failure never rolls
 *   back the parent business transaction (mirrors: try/catch in original).
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class NotificationService {

    private final NotificationRepository notificationRepository;
    private final UserRepository         userRepository;
    private final RealTimeEventService   realTimeEventService;

    // ── createNotification (shared helper) ───────────────────────────────────

    /**
     * Creates one notification record.
     * Runs in its own transaction (REQUIRES_NEW) so a DB failure here
     * does not roll back the calling business operation — mirrors the
     * original Node.js behavior where createNotification is wrapped in
     * a try/catch that swallows errors silently.
     *
     * @param recipientId  User ID of the notification recipient
     * @param recipientRole Role of the recipient
     * @param type         One of the NotificationType constants
     * @param title        Notification title
     * @param message      Notification message body
     * @param redirectUrl  Frontend URL to navigate to (nullable)
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void createNotification(Long recipientId, UserRole recipientRole,
                                    String type, String title, String message,
                                    String redirectUrl) {
        User recipient = userRepository.findById(recipientId).orElse(null);
        if (recipient == null) {
            log.warn("createNotification: recipient userId={} not found — skipping", recipientId);
            return;
        }

        Notification notification = Notification.builder()
                .recipient(recipient)
                .recipientRole(recipientRole)
                .type(type)
                .title(title)
                .message(message)
                .redirectUrl(redirectUrl)
                .isRead(false)
                .build();

        try {
            notificationRepository.save(notification);

            // Real-time push over WebSocket — best-effort (fires on the
            // recipient's private /user/queue/events stream).
            realTimeEventService.emitToUser(recipientId, "notification", Map.of(
                    "type", type,
                    "title", title,
                    "message", message,
                    "redirectUrl", redirectUrl != null ? redirectUrl : ""
            ));

            log.debug("Notification created type={} recipientId={}", type, recipientId);
        } catch (Exception e) {
            // Swallow — mirrors original try/catch in createNotification
            log.error("Failed to create notification type={} recipientId={}: {}",
                    type, recipientId, e.getMessage());
        }
    }

    // ── GET /api/notifications ────────────────────────────────────────────────

    /**
     * Paginated notifications for the authenticated user.
     * Returns { notifications[], unreadCount, pagination:{page,limit,total,pages} }
     * Mirrors getNotifications in the original Node.js controller.
     * Default: page=1, limit=20.
     */
    @Transactional(readOnly = true)
    public NotificationPageDto getNotifications(Long userId, int page, int limit) {
        int safePage  = Math.max(1, page);
        int safeLimit = Math.min(Math.max(1, limit), 100);

        Page<Notification> dbPage = notificationRepository
                .findByRecipientIdOrderByCreatedAtDesc(
                        userId, PageRequest.of(safePage - 1, safeLimit));

        long unreadCount = notificationRepository.countByRecipientIdAndIsReadFalse(userId);

        Map<String, Object> pagination = new LinkedHashMap<>();
        pagination.put("page",  safePage);
        pagination.put("limit", safeLimit);
        pagination.put("total", dbPage.getTotalElements());
        pagination.put("pages", dbPage.getTotalPages());

        return NotificationPageDto.builder()
                .notifications(dbPage.getContent().stream()
                        .map(NotificationDto::from).toList())
                .unreadCount(unreadCount)
                .pagination(pagination)
                .build();
    }

    // ── GET /api/notifications/unread-count ───────────────────────────────────

    @Transactional(readOnly = true)
    public long getUnreadCount(Long userId) {
        return notificationRepository.countByRecipientIdAndIsReadFalse(userId);
    }

    // ── PATCH /api/notifications/:id/read ─────────────────────────────────────

    /**
     * Mark a single notification as read.
     * Returns 404 when not found or not owned by the caller.
     */
    @Transactional
    public void markAsRead(Long notificationId, Long userId) {
        Notification notification = notificationRepository
                .findByIdAndRecipientId(notificationId, userId)
                .orElseThrow(() -> ApiException.notFound("Notification not found"));

        if (!notification.isRead()) {
            notification.setRead(true);
            notificationRepository.save(notification);
        }
    }

    // ── PATCH /api/notifications/read-all ────────────────────────────────────

    @Transactional
    public void markAllAsRead(Long userId) {
        notificationRepository.markAllAsRead(userId);
    }
}
