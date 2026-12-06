package com.garagemate.api.websocket;

import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;
import org.springframework.messaging.simp.config.ChannelRegistration;
import org.springframework.messaging.simp.config.MessageBrokerRegistry;
import org.springframework.web.socket.config.annotation.EnableWebSocketMessageBroker;
import org.springframework.web.socket.config.annotation.StompEndpointRegistry;
import org.springframework.web.socket.config.annotation.WebSocketMessageBrokerConfigurer;

/**
 * WebSocket/STOMP configuration — replaces the MERN Socket.IO server.
 *
 * Endpoint:  /ws (with SockJS fallback)
 * Broker:    /topic (broadcast), /queue (user-private via /user prefix)
 * App prefix: /app (client → server message mappings)
 * User prefix: /user (Spring user-destination isolation)
 *
 * Destinations:
 *   /user/queue/events          — per-user private event stream (notifications,
 *                                 payment:success, request:status-changed, etc.)
 *   /topic/request/{id}         — request-scoped room (chat, status, mechanic location)
 *   /topic/role/{ROLE}          — role broadcast (e.g. ADMIN)
 *
 * Auth: CONNECT frame must carry an Authorization: Bearer <access-token>
 * native header (WebSocketAuthInterceptor). Subscriptions to request topics
 * are authorization-checked (WebSocketSubscriptionGuard).
 */
@Configuration
@EnableWebSocketMessageBroker
@RequiredArgsConstructor
public class WebSocketConfig implements WebSocketMessageBrokerConfigurer {

    private final WebSocketAuthInterceptor authInterceptor;
    private final WebSocketSubscriptionGuard subscriptionGuard;

    @Value("${app.cors.allowed-origins:http://localhost:5173}")
    private String allowedOrigins;

    @Override
    public void configureMessageBroker(MessageBrokerRegistry registry) {
        registry.enableSimpleBroker("/topic", "/queue");
        registry.setApplicationDestinationPrefixes("/app");
        registry.setUserDestinationPrefix("/user");
    }

    @Override
    public void registerStompEndpoints(StompEndpointRegistry registry) {
        registry.addEndpoint("/ws")
                .setAllowedOriginPatterns(allowedOrigins.split(","))
                .withSockJS();
    }

    @Override
    public void configureClientInboundChannel(ChannelRegistration registration) {
        registration.interceptors(authInterceptor, subscriptionGuard);
    }
}
