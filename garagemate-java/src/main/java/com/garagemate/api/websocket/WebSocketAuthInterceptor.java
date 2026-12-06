package com.garagemate.api.websocket;

import com.garagemate.api.security.JwtClaims;
import com.garagemate.api.security.JwtTokenProvider;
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
 * STOMP authentication — mirrors the MERN Socket.IO handshake auth middleware.
 *
 * CONNECT frame must carry a native header:
 *   Authorization: Bearer <accessToken>
 *
 * On valid token: a StompPrincipal is attached to the session.
 * On missing/invalid token: the CONNECT is rejected (MessagingException)
 * and on SEND/frames without an authenticated principal the frame is dropped.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class WebSocketAuthInterceptor implements ChannelInterceptor {

    private final JwtTokenProvider jwtTokenProvider;

    @Override
    public Message<?> preSend(Message<?> message, MessageChannel channel) {
        StompHeaderAccessor accessor = MessageHeaderAccessor.getAccessor(
                message, StompHeaderAccessor.class);
        if (accessor == null) return message;

        StompCommand command = accessor.getCommand();
        if (command == null) return message;

        switch (command) {
            case CONNECT -> authenticate(accessor);
            case SEND, SUBSCRIBE -> requirePrincipal(accessor);
            default -> { /* DISCONNECT, UNSUBSCRIBE, etc. — pass through */ }
        }
        return message;
    }

    private void authenticate(StompHeaderAccessor accessor) {
        String auth = accessor.getFirstNativeHeader("Authorization");
        String token = (auth != null && auth.startsWith("Bearer "))
                ? auth.substring(7)
                : null;

        if (token == null || token.isBlank()) {
            throw new org.springframework.messaging.MessagingException(
                    "Authentication required");
        }

        JwtClaims claims;
        try {
            claims = jwtTokenProvider.parseAccessToken(token);
        } catch (Exception e) {
            log.warn("WebSocket CONNECT with invalid/expired token — rejecting");
            throw new org.springframework.messaging.MessagingException(
                    "Invalid or expired token");
        }

        accessor.setUser(new StompPrincipal(
                claims.getUserId(), claims.getRole(), claims.getEmail()));
        log.info("WebSocket connected: userId={} role={}",
                claims.getUserId(), claims.getRole());
    }

    private void requirePrincipal(StompHeaderAccessor accessor) {
        if (accessor.getUser() == null) {
            log.warn("WebSocket {} without authenticated principal — dropping",
                    accessor.getCommand());
            throw new org.springframework.messaging.MessagingException(
                    "Authentication required");
        }
    }
}
