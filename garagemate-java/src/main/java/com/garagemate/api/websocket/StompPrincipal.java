package com.garagemate.api.websocket;

import com.garagemate.api.domain.user.UserRole;

import java.security.Principal;

/**
 * Principal attached to an authenticated STOMP session.
 * Name = userId (string) — matches Spring's convertAndSendToUser key.
 */
public class StompPrincipal implements Principal {

    private final Long userId;
    private final UserRole role;
    private final String email;

    public StompPrincipal(Long userId, UserRole role, String email) {
        this.userId = userId;
        this.role = role;
        this.email = email;
    }

    @Override
    public String getName() {
        return userId.toString();
    }

    public Long getUserId() {
        return userId;
    }

    public UserRole getRole() {
        return role;
    }

    public String getEmail() {
        return email;
    }
}
