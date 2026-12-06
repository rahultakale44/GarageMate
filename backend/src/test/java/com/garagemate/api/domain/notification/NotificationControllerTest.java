package com.garagemate.api.domain.notification;

import com.garagemate.api.config.TestSecurityConfig;
import com.garagemate.api.domain.notification.dto.NotificationDto;
import com.garagemate.api.domain.notification.dto.NotificationPageDto;
import com.garagemate.api.domain.user.UserRole;
import com.garagemate.api.exception.ApiException;
import com.garagemate.api.security.JwtAuthenticationFilter;
import com.garagemate.api.security.UserPrincipal;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.FilterType;
import org.springframework.context.annotation.Import;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;
import java.util.Map;

import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doThrow;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@WebMvcTest(
    controllers = NotificationController.class,
    excludeFilters = @ComponentScan.Filter(
        type = FilterType.ASSIGNABLE_TYPE,
        classes = JwtAuthenticationFilter.class
    )
)
@Import(TestSecurityConfig.class)
@DisplayName("NotificationController (web layer)")
class NotificationControllerTest {

    @Autowired MockMvc mockMvc;
    @MockBean  NotificationService notificationService;

    @BeforeEach
    void setUp() { setUserPrincipal(); }

    // ── GET /api/notifications ────────────────────────────────────────────────

    @Test @DisplayName("GET /api/notifications → 200 with paginated data")
    void getNotifications() throws Exception {
        NotificationDto notif = NotificationDto.builder()
                ._id("100").type(NotificationType.GARAGE_ACCEPTED)
                .title("Garage Accepted").message("msg").isRead(false).build();
        NotificationPageDto page = NotificationPageDto.builder()
                .notifications(List.of(notif)).unreadCount(1L)
                .pagination(Map.of("page",1,"limit",20,"total",1L,"pages",1))
                .build();
        given(notificationService.getNotifications(1L, 1, 20)).willReturn(page);

        mockMvc.perform(get("/api/notifications"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.notifications[0]._id").value("100"))
                .andExpect(jsonPath("$.data.unreadCount").value(1))
                .andExpect(jsonPath("$.data.pagination.page").value(1));
    }

    @Test @DisplayName("GET /api/notifications → 403 unauthenticated")
    void unauthenticated() throws Exception {
        SecurityContextHolder.clearContext();
        mockMvc.perform(get("/api/notifications"))
                .andExpect(status().isForbidden());
    }

    // ── GET /api/notifications/unread-count ───────────────────────────────────

    @Test @DisplayName("GET /api/notifications/unread-count → 200 with count")
    void getUnreadCount() throws Exception {
        given(notificationService.getUnreadCount(1L)).willReturn(7L);

        mockMvc.perform(get("/api/notifications/unread-count"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.count").value(7));
    }

    // ── PATCH /api/notifications/read-all ─────────────────────────────────────

    @Test @DisplayName("PATCH /api/notifications/read-all → 200")
    void markAllAsRead() throws Exception {
        doNothing().when(notificationService).markAllAsRead(1L);

        mockMvc.perform(patch("/api/notifications/read-all"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.message").value("All notifications marked as read"));
    }

    // ── PATCH /api/notifications/:id/read ─────────────────────────────────────

    @Test @DisplayName("PATCH /api/notifications/100/read → 200")
    void markAsRead() throws Exception {
        doNothing().when(notificationService).markAsRead(100L, 1L);

        mockMvc.perform(patch("/api/notifications/100/read"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.message").value("Notification marked as read"));
    }

    @Test @DisplayName("PATCH /api/notifications/999/read → 404 for another user")
    void markAsReadNotFound() throws Exception {
        doThrow(ApiException.notFound("Notification not found"))
                .when(notificationService).markAsRead(999L, 1L);

        mockMvc.perform(patch("/api/notifications/999/read"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.success").value(false));
    }

    @Test @DisplayName("Any role can access notifications (no role restriction)")
    void garageOwnerCanAccess() throws Exception {
        UserPrincipal p = UserPrincipal.builder()
                .userId(2L).email("owner@test.com").role(UserRole.GARAGE_OWNER).build();
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(p, null,
                        List.of(new SimpleGrantedAuthority("ROLE_GARAGE_OWNER"))));
        given(notificationService.getUnreadCount(2L)).willReturn(0L);

        mockMvc.perform(get("/api/notifications/unread-count"))
                .andExpect(status().isOk());
    }

    // ── Helpers ───────────────────────────────────────────────────────────────

    private void setUserPrincipal() {
        UserPrincipal p = UserPrincipal.builder()
                .userId(1L).email("alice@test.com").role(UserRole.USER).build();
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(p, null,
                        List.of(new SimpleGrantedAuthority("ROLE_USER"))));
    }
}
