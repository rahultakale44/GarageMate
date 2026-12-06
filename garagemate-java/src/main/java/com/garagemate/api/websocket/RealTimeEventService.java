package com.garagemate.api.websocket;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.Map;

/**
 * Real-time event bridge — mirrors the MERN Socket.IO helpers
 * (emitToUser / emitToRequest / emitToRole).
 *
 * Every emission is fire-and-forget: broker failures are caught and logged
 * so a WebSocket outage can NEVER roll back or fail a business transaction
 * (same guarantee the MERN global.io null-checks provided).
 *
 * Wire format (single generic envelope, so the frontend needs exactly one
 * subscription per stream):
 *   /user/queue/events  → { event: "request:status-changed", data: {...}, timestamp }
 *   /topic/request/{id}  → { event: "message:new", data: {...}, timestamp }
 *   /topic/role/{ROLE}  → { event: "...", data: {...}, timestamp }
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class RealTimeEventService {

    private final SimpMessagingTemplate messagingTemplate;

    /** Mirrors emitToUser(userId, event, data) → user:{userId} room. */
    public void emitToUser(Long userId, String event, Map<String, Object> data) {
        send("/user/" + userId + "/queue/events", event, data);
    }

    /** Mirrors emitToRequest(requestId, event, data) → request:{requestId} room. */
    public void emitToRequest(Long requestId, String event, Map<String, Object> data) {
        send("/topic/request/" + requestId, event, data);
    }

    /** Mirrors emitToRole(role, event, data) → role:{role} room. */
    public void emitToRole(String role, String event, Map<String, Object> data) {
        send("/topic/role/" + role, event, data);
    }

    private void send(String destination, String event, Map<String, Object> data) {
        try {
            messagingTemplate.convertAndSend(destination, Map.of(
                    "event", event,
                    "data", data != null ? data : Map.of(),
                    "timestamp", LocalDateTime.now().toString()
            ));
        } catch (Exception e) {
            // Never propagate — real-time delivery is best-effort
            log.warn("Real-time emit failed (event={} dest={}): {}",
                    event, destination, e.getMessage());
        }
    }
}
