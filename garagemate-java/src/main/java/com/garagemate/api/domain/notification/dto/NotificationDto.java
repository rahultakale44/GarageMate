package com.garagemate.api.domain.notification.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.garagemate.api.domain.notification.Notification;
import com.garagemate.api.domain.user.UserRole;
import lombok.Builder;
import lombok.Getter;

import java.time.LocalDateTime;

/**
 * Notification response DTO.
 * Uses _id (String) to match MongoDB ObjectId convention the frontend expects.
 */
@Getter
@Builder
@JsonInclude(JsonInclude.Include.NON_NULL)
public class NotificationDto {

    private final String _id;
    private final String recipient;    // userId as String
    private final UserRole recipientRole;
    private final String title;
    private final String message;
    private final String type;
    private final boolean isRead;
    private final String redirectUrl;
    private final String metadata;
    private final LocalDateTime createdAt;
    private final LocalDateTime updatedAt;

    public static NotificationDto from(Notification n) {
        return NotificationDto.builder()
                ._id(n.getId().toString())
                .recipient(n.getRecipient() != null
                        ? n.getRecipient().getId().toString() : null)
                .recipientRole(n.getRecipientRole())
                .title(n.getTitle())
                .message(n.getMessage())
                .type(n.getType())
                .isRead(n.isRead())
                .redirectUrl(n.getRedirectUrl())
                .metadata(n.getMetadata())
                .createdAt(n.getCreatedAt())
                .updatedAt(n.getUpdatedAt())
                .build();
    }
}
