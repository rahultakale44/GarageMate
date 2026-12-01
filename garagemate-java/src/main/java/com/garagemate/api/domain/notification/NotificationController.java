package com.garagemate.api.domain.notification;

import com.garagemate.api.common.ApiResponse;
import com.garagemate.api.domain.notification.dto.NotificationPageDto;
import com.garagemate.api.security.UserPrincipal;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

/**
 * Notification endpoints — mirrors Node.js notificationRoutes.ts exactly.
 *
 * All routes require authentication (any role).
 * No role restriction beyond being authenticated — mirrors router.use(authenticate).
 *
 * GET  /api/notifications            — paginated notifications
 * GET  /api/notifications/unread-count — unread count only
 * PATCH /api/notifications/:id/read  — mark one as read
 * PATCH /api/notifications/read-all  — mark all as read
 *
 * NOTE: /read-all must be declared BEFORE /:id/read in Spring MVC
 * to prevent 'read-all' being matched as an ID value.
 */
@RestController
@RequestMapping("/api/notifications")
@PreAuthorize("isAuthenticated()")
@RequiredArgsConstructor
public class NotificationController {

    private final NotificationService notificationService;

    // ── GET /api/notifications ────────────────────────────────────────────────

    @GetMapping
    public ResponseEntity<ApiResponse<NotificationPageDto>> getNotifications(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestParam(defaultValue = "1")  int page,
            @RequestParam(defaultValue = "20") int limit) {

        NotificationPageDto data = notificationService.getNotifications(
                principal.getUserId(), page, limit);
        return ResponseEntity.ok(ApiResponse.success(data));
    }

    // ── GET /api/notifications/unread-count ───────────────────────────────────

    @GetMapping("/unread-count")
    public ResponseEntity<ApiResponse<Map<String, Long>>> getUnreadCount(
            @AuthenticationPrincipal UserPrincipal principal) {

        long count = notificationService.getUnreadCount(principal.getUserId());
        return ResponseEntity.ok(ApiResponse.success(Map.of("count", count)));
    }

    // ── PATCH /api/notifications/read-all (BEFORE /:id/read) ─────────────────

    @PatchMapping("/read-all")
    public ResponseEntity<ApiResponse<Void>> markAllAsRead(
            @AuthenticationPrincipal UserPrincipal principal) {

        notificationService.markAllAsRead(principal.getUserId());
        return ResponseEntity.ok(ApiResponse.success(
                "All notifications marked as read", null));
    }

    // ── PATCH /api/notifications/:id/read ─────────────────────────────────────

    @PatchMapping("/{id}/read")
    public ResponseEntity<ApiResponse<Void>> markAsRead(
            @AuthenticationPrincipal UserPrincipal principal,
            @PathVariable Long id) {

        notificationService.markAsRead(id, principal.getUserId());
        return ResponseEntity.ok(ApiResponse.success(
                "Notification marked as read", null));
    }
}
