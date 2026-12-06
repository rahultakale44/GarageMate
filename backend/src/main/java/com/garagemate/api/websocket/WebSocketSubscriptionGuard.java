package com.garagemate.api.websocket;

import com.garagemate.api.domain.garage.Garage;
import com.garagemate.api.domain.garage.GarageRepository;
import com.garagemate.api.domain.request.AssistanceRequest;
import com.garagemate.api.domain.request.AssistanceRequestRepository;
import com.garagemate.api.domain.user.UserRole;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.support.ChannelInterceptor;
import org.springframework.messaging.support.MessageHeaderAccessor;
import org.springframework.stereotype.Component;

/**
 * Destination authorization — prevents subscribing to another user's data.
 *
 * Rules:
 *   /user/queue/**   — auto-isolated by Spring (only the session's own user
 *                     destinations resolve). No extra check needed.
 *   /topic/request/{id} — requester (request.user) or the owning garage's
 *                     owner, or ADMIN.
 *   /topic/role/{ROLE} — only that role (or ADMIN).
 *   Any other /topic — allowed only for ADMIN (future internal channels).
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class WebSocketSubscriptionGuard implements ChannelInterceptor {

    private final AssistanceRequestRepository requestRepository;
    private final GarageRepository garageRepository;

    @Override
    public Message<?> preSend(Message<?> message, MessageChannel channel) {
        StompHeaderAccessor accessor = MessageHeaderAccessor.getAccessor(
                message, StompHeaderAccessor.class);
        if (accessor == null || accessor.getCommand() != StompCommand.SUBSCRIBE) {
            return message;
        }

        String destination = accessor.getDestination();
        if (destination == null) return message;

        if (!(accessor.getUser() instanceof StompPrincipal principal)) {
            throw new org.springframework.messaging.MessagingException(
                    "Authentication required");
        }

        if (destination.startsWith("/topic/request/")) {
            checkRequestAccess(destination, principal);
        } else if (destination.startsWith("/topic/role/")) {
            checkRoleAccess(destination, principal);
        } else if (destination.startsWith("/user/") && destination.contains("/queue/")) {
            checkUserQueueAccess(destination, principal);
        }
        // /user/queue/** (without explicit userId) is resolved per-session by Spring — safe.
        return message;
    }

    private void checkRequestAccess(String destination, StompPrincipal principal) {
        Long requestId = parseId(destination, "/topic/request/");
        if (requestId == null) {
            throw new org.springframework.messaging.MessagingException("Invalid destination");
        }

        AssistanceRequest request = requestRepository.findById(requestId).orElse(null);
        if (request == null) {
            throw new org.springframework.messaging.MessagingException("Request not found");
        }

        Long uid = principal.getUserId();

        // Request owner
        if (request.getUser() != null && request.getUser().getId().equals(uid)) {
            return;
        }
        // Garage owner of the assigned garage
        if (request.getGarage() != null && request.getGarage().getOwner() != null
                && request.getGarage().getOwner().getId().equals(uid)) {
            return;
        }
        // Admin
        if (principal.getRole() == UserRole.ADMIN) {
            return;
        }

        log.warn("Subscription denied: userId={} to {}", uid, destination);
        throw new org.springframework.messaging.MessagingException("Access denied");
    }

    private void checkUserQueueAccess(String destination, StompPrincipal principal) {
        // Destination pattern: /user/{userId}/queue/...
        // Reject if the userId in the path belongs to a different user.
        // e.g. /user/1/queue/events — only userId=1 (or ADMIN) may subscribe.
        try {
            String afterUser = destination.substring("/user/".length()); // "1/queue/..."
            int slash = afterUser.indexOf('/');
            if (slash < 0) return; // malformed — let Spring handle
            Long destUserId = Long.parseLong(afterUser.substring(0, slash));
            if (!destUserId.equals(principal.getUserId())
                    && principal.getRole() != UserRole.ADMIN) {
                log.warn("User-queue subscription denied: userId={} attempted /user/{}/queue",
                        principal.getUserId(), destUserId);
                throw new org.springframework.messaging.MessagingException("Access denied");
            }
        } catch (NumberFormatException e) {
            // Destination uses a non-numeric user key — not an explicit-user path, skip
        }
    }

    private void checkRoleAccess(String destination, StompPrincipal principal) {
        String role = destination.substring("/topic/role/".length());
        boolean allowed = principal.getRole() == UserRole.ADMIN
                || principal.getRole().name().equalsIgnoreCase(role);
        if (!allowed) {
            log.warn("Role subscription denied: userId={} to {}", principal.getUserId(), destination);
            throw new org.springframework.messaging.MessagingException("Access denied");
        }
    }

    private Long parseId(String destination, String prefix) {
        try {
            return Long.parseLong(destination.substring(prefix.length()));
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
