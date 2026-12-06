package com.garagemate.api.websocket;

import com.garagemate.api.domain.user.UserRole;
import com.garagemate.api.security.JwtClaims;
import com.garagemate.api.security.JwtTokenProvider;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessagingException;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.support.MessageBuilder;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
@DisplayName("WebSocketAuthInterceptor")
class WebSocketAuthInterceptorTest {

    @Mock private JwtTokenProvider jwtTokenProvider;

    @InjectMocks private WebSocketAuthInterceptor interceptor;

    private Message<?> buildConnect(String authHeader) {
        StompHeaderAccessor acc = StompHeaderAccessor.create(StompCommand.CONNECT);
        if (authHeader != null) acc.addNativeHeader("Authorization", authHeader);
        acc.setLeaveMutable(true);
        return MessageBuilder.createMessage(new byte[0], acc.getMessageHeaders());
    }

    // ── CONNECT ───────────────────────────────────────────────────────────────

    @Nested @DisplayName("CONNECT")
    class Connect {

        @Test @DisplayName("valid token → StompPrincipal attached to session")
        void validToken() {
            given(jwtTokenProvider.parseAccessToken("tok123"))
                    .willReturn(JwtClaims.builder()
                            .userId(1L).role(UserRole.USER).email("a@t.com").build());

            Message<?> msg = interceptor.preSend(buildConnect("Bearer tok123"), null);

            StompHeaderAccessor out = StompHeaderAccessor.wrap(msg);
            assertThat(out.getUser()).isInstanceOf(StompPrincipal.class);
            assertThat(((StompPrincipal) out.getUser()).getUserId()).isEqualTo(1L);
            assertThat(((StompPrincipal) out.getUser()).getRole()).isEqualTo(UserRole.USER);
        }

        @Test @DisplayName("missing Authorization header → rejected")
        void missingToken() {
            assertThatThrownBy(() -> interceptor.preSend(buildConnect(null), null))
                    .isInstanceOf(MessagingException.class)
                    .hasMessageContaining("Authentication required");
        }

        @Test @DisplayName("non-Bearer prefix → rejected")
        void nonBearerPrefix() {
            assertThatThrownBy(() -> interceptor.preSend(buildConnect("Basic tok"), null))
                    .isInstanceOf(MessagingException.class)
                    .hasMessageContaining("Authentication required");
        }

        @Test @DisplayName("expired/invalid token → rejected with meaningful message")
        void expiredToken() {
            given(jwtTokenProvider.parseAccessToken("expired"))
                    .willThrow(new RuntimeException("Token expired"));

            assertThatThrownBy(() ->
                    interceptor.preSend(buildConnect("Bearer expired"), null))
                    .isInstanceOf(MessagingException.class)
                    .hasMessageContaining("Invalid or expired token");
        }

        @Test @DisplayName("valid GARAGE_OWNER token sets correct role")
        void garageOwnerRole() {
            given(jwtTokenProvider.parseAccessToken("owner_tok"))
                    .willReturn(JwtClaims.builder()
                            .userId(2L).role(UserRole.GARAGE_OWNER).email("o@t.com").build());

            Message<?> msg = interceptor.preSend(buildConnect("Bearer owner_tok"), null);

            StompPrincipal p = (StompPrincipal) StompHeaderAccessor.wrap(msg).getUser();
            assertThat(p.getRole()).isEqualTo(UserRole.GARAGE_OWNER);
        }
    }

    // ── SUBSCRIBE without principal ───────────────────────────────────────────

    @Nested @DisplayName("SUBSCRIBE/SEND without principal")
    class NoPrincipal {

        @Test @DisplayName("SUBSCRIBE without authenticated session → rejected")
        void subscribeWithoutPrincipal() {
            StompHeaderAccessor acc = StompHeaderAccessor.create(StompCommand.SUBSCRIBE);
            acc.setDestination("/user/queue/events");
            acc.setLeaveMutable(true);
            Message<?> msg = MessageBuilder.createMessage(new byte[0], acc.getMessageHeaders());

            assertThatThrownBy(() -> interceptor.preSend(msg, null))
                    .isInstanceOf(MessagingException.class)
                    .hasMessageContaining("Authentication required");
        }

        @Test @DisplayName("SEND without authenticated session → rejected")
        void sendWithoutPrincipal() {
            StompHeaderAccessor acc = StompHeaderAccessor.create(StompCommand.SEND);
            acc.setDestination("/app/request/1/message");
            acc.setLeaveMutable(true);
            Message<?> msg = MessageBuilder.createMessage(new byte[0], acc.getMessageHeaders());

            assertThatThrownBy(() -> interceptor.preSend(msg, null))
                    .isInstanceOf(MessagingException.class)
                    .hasMessageContaining("Authentication required");
        }
    }

    // ── DISCONNECT (always pass through) ─────────────────────────────────────

    @Test @DisplayName("DISCONNECT is always passed through")
    void disconnectPassthrough() {
        StompHeaderAccessor acc = StompHeaderAccessor.create(StompCommand.DISCONNECT);
        acc.setLeaveMutable(true);
        Message<?> msg = MessageBuilder.createMessage(new byte[0], acc.getMessageHeaders());

        assertThatCode(() -> interceptor.preSend(msg, null))
                .doesNotThrowAnyException();
    }
}
