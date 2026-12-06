package com.garagemate.api.websocket;

import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.messaging.simp.SimpMessagingTemplate;

import java.util.Map;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
@DisplayName("RealTimeEventService")
class RealTimeEventServiceTest {

    @Mock private SimpMessagingTemplate messagingTemplate;

    @InjectMocks private RealTimeEventService svc;

    // ── emitToUser ────────────────────────────────────────────────────────────

    @Nested @DisplayName("emitToUser")
    class EmitToUser {

        @Test @DisplayName("sends to /user/{userId}/queue/events with correct envelope")
        void sendsToUserDestination() {
            svc.emitToUser(1L, "notification", Map.of("type", "REVIEW_RECEIVED"));

            verify(messagingTemplate).convertAndSend(
                    eq("/user/1/queue/events"),
                    argThat((Map<String, Object> m) ->
                            "notification".equals(m.get("event"))
                            && m.containsKey("timestamp")));
        }

        @Test @DisplayName("broker failure is swallowed — never propagates")
        void brokerFailureSwallowed() {
            doThrow(new RuntimeException("broker down"))
                    .when(messagingTemplate).convertAndSend(anyString(), any(Object.class));

            assertThatCode(() -> svc.emitToUser(1L, "request:status-changed", Map.of()))
                    .doesNotThrowAnyException();
        }
    }

    // ── emitToRequest ─────────────────────────────────────────────────────────

    @Nested @DisplayName("emitToRequest")
    class EmitToRequest {

        @Test @DisplayName("sends to /topic/request/{requestId}")
        void sendsToRequestTopic() {
            svc.emitToRequest(100L, "message:new", Map.of("message", "Hello"));

            verify(messagingTemplate).convertAndSend(
                    eq("/topic/request/100"),
                    argThat((Map<String, Object> m) ->
                            "message:new".equals(m.get("event"))));
        }

        @Test @DisplayName("broker failure is swallowed")
        void brokerFailureSwallowed() {
            doThrow(new RuntimeException("broker down"))
                    .when(messagingTemplate).convertAndSend(anyString(), any(Object.class));

            assertThatCode(() -> svc.emitToRequest(100L, "request:status-changed", Map.of()))
                    .doesNotThrowAnyException();
        }
    }

    // ── emitToRole ────────────────────────────────────────────────────────────

    @Nested @DisplayName("emitToRole")
    class EmitToRole {

        @Test @DisplayName("sends to /topic/role/{ROLE}")
        void sendsToRoleTopic() {
            svc.emitToRole("ADMIN", "request:status-changed", Map.of("requestId", 1L));

            verify(messagingTemplate).convertAndSend(
                    eq("/topic/role/ADMIN"),
                    argThat((Map<String, Object> m) ->
                            "request:status-changed".equals(m.get("event"))));
        }

        @Test @DisplayName("null data map is handled safely")
        void nullDataHandledSafely() {
            assertThatCode(() -> svc.emitToRole("USER", "notification", null))
                    .doesNotThrowAnyException();

            verify(messagingTemplate).convertAndSend(
                    eq("/topic/role/USER"),
                    argThat((Map<String, Object> m) -> m.containsKey("data")));
        }
    }

    // ── Notification delivery integration ────────────────────────────────────

    @Test @DisplayName("request:status-changed emitted to user destination")
    void requestStatusChangedToUser() {
        svc.emitToUser(1L, "request:status-changed",
                Map.of("requestId", 100, "status", "MECHANIC_ON_THE_WAY"));

        verify(messagingTemplate).convertAndSend(
                eq("/user/1/queue/events"),
                argThat((Map<String, Object> m) -> {
                    @SuppressWarnings("unchecked")
                    Map<String, Object> data = (Map<String, Object>) m.get("data");
                    return "request:status-changed".equals(m.get("event"))
                            && "MECHANIC_ON_THE_WAY".equals(data.get("status"));
                }));
    }

    @Test @DisplayName("payment:success emitted to user destination")
    void paymentSuccessToUser() {
        svc.emitToUser(1L, "payment:success", Map.of("requestId", 100));

        verify(messagingTemplate).convertAndSend(
                eq("/user/1/queue/events"),
                argThat((Map<String, Object> m) ->
                        "payment:success".equals(m.get("event"))));
    }
}
