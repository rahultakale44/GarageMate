package com.garagemate.api.domain.notification.dto;

import lombok.Builder;
import lombok.Getter;

import java.util.List;
import java.util.Map;

/**
 * Paginated notification response — mirrors the original Node.js structure:
 * {
 *   notifications: [...],
 *   unreadCount: N,
 *   pagination: { page, limit, total, pages }
 * }
 */
@Getter
@Builder
public class NotificationPageDto {
    private final List<NotificationDto> notifications;
    private final long unreadCount;
    private final Map<String, Object> pagination;
}
