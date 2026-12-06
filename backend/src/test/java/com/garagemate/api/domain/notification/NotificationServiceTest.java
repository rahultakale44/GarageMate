package com.garagemate.api.domain.notification;

import com.garagemate.api.domain.notification.dto.NotificationDto;
import com.garagemate.api.domain.notification.dto.NotificationPageDto;
import com.garagemate.api.domain.user.User;
import com.garagemate.api.domain.user.UserRepository;
import com.garagemate.api.domain.user.UserRole;
import com.garagemate.api.exception.ApiException;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
@DisplayName("NotificationService")
class NotificationServiceTest {

    @Mock private NotificationRepository notificationRepository;
    @Mock private UserRepository         userRepository;
    @Mock private com.garagemate.api.websocket.RealTimeEventService realTimeEventService;

    @InjectMocks private NotificationService svc;

    private User recipient;
    private Notification sampleNotif;

    @BeforeEach
    void setUp() {
        recipient = User.builder()
                .id(1L).name("Alice").email("alice@test.com").role(UserRole.USER).build();

        sampleNotif = new Notification();
        sampleNotif.setId(100L);
        sampleNotif.setRecipient(recipient);
        sampleNotif.setRecipientRole(UserRole.USER);
        sampleNotif.setType(NotificationType.GARAGE_ACCEPTED);
        sampleNotif.setTitle("Garage Accepted");
        sampleNotif.setMessage("Test garage accepted your request");
        sampleNotif.setRead(false);
        sampleNotif.setCreatedAt(LocalDateTime.now());
        sampleNotif.setUpdatedAt(LocalDateTime.now());
    }

    // ── createNotification ────────────────────────────────────────────────────

    @Nested @DisplayName("createNotification")
    class CreateNotification {

        @Test @DisplayName("saves notification with correct fields")
        void savesCorrectly() {
            given(userRepository.findById(1L)).willReturn(Optional.of(recipient));
            given(notificationRepository.save(any())).willReturn(sampleNotif);

            svc.createNotification(1L, UserRole.USER,
                    NotificationType.GARAGE_ACCEPTED,
                    "Garage Accepted", "Test garage accepted your request",
                    "/user/requests/100");

            ArgumentCaptor<Notification> captor = ArgumentCaptor.forClass(Notification.class);
            verify(notificationRepository).save(captor.capture());
            Notification saved = captor.getValue();
            assertThat(saved.getType()).isEqualTo(NotificationType.GARAGE_ACCEPTED);
            assertThat(saved.getTitle()).isEqualTo("Garage Accepted");
            assertThat(saved.getRecipient()).isEqualTo(recipient);
            assertThat(saved.isRead()).isFalse();
        }

        @Test @DisplayName("swallows error when recipient not found (mirrors original try/catch)")
        void swallowsMissingRecipient() {
            given(userRepository.findById(99L)).willReturn(Optional.empty());

            // Should not throw
            svc.createNotification(99L, UserRole.USER,
                    NotificationType.OFFER_RECEIVED, "T", "M", null);

            verify(notificationRepository, never()).save(any());
        }

        @Test @DisplayName("swallows DB save failure without propagating")
        void swallowsSaveFailure() {
            given(userRepository.findById(1L)).willReturn(Optional.of(recipient));
            given(notificationRepository.save(any()))
                    .willThrow(new RuntimeException("DB error"));

            // Must not throw
            svc.createNotification(1L, UserRole.USER,
                    NotificationType.MECHANIC_ASSIGNED, "T", "M", null);
        }
    }

    // ── getNotifications ──────────────────────────────────────────────────────

    @Nested @DisplayName("getNotifications")
    class GetNotifications {

        @Test @DisplayName("returns paginated notifications with unreadCount and pagination")
        void returnsPaginatedResult() {
            given(notificationRepository.findByRecipientIdOrderByCreatedAtDesc(
                    eq(1L), any(Pageable.class)))
                    .willReturn(new PageImpl<>(List.of(sampleNotif)));
            given(notificationRepository.countByRecipientIdAndIsReadFalse(1L)).willReturn(3L);

            NotificationPageDto result = svc.getNotifications(1L, 1, 20);

            assertThat(result.getNotifications()).hasSize(1);
            assertThat(result.getNotifications().get(0).get_id()).isEqualTo("100");
            assertThat(result.getUnreadCount()).isEqualTo(3L);
            assertThat(result.getPagination()).containsEntry("page", 1);
            assertThat(result.getPagination()).containsEntry("limit", 20);
        }

        @Test @DisplayName("empty page returns empty list and zero unreadCount")
        void emptyPage() {
            given(notificationRepository.findByRecipientIdOrderByCreatedAtDesc(
                    eq(1L), any(Pageable.class)))
                    .willReturn(new PageImpl<>(List.of()));
            given(notificationRepository.countByRecipientIdAndIsReadFalse(1L)).willReturn(0L);

            NotificationPageDto result = svc.getNotifications(1L, 1, 20);
            assertThat(result.getNotifications()).isEmpty();
            assertThat(result.getUnreadCount()).isZero();
        }

        @Test @DisplayName("isRead field serialized correctly in DTO")
        void isReadSerializedCorrectly() {
            sampleNotif.setRead(false);
            given(notificationRepository.findByRecipientIdOrderByCreatedAtDesc(
                    eq(1L), any(Pageable.class)))
                    .willReturn(new PageImpl<>(List.of(sampleNotif)));
            given(notificationRepository.countByRecipientIdAndIsReadFalse(1L)).willReturn(1L);

            NotificationPageDto result = svc.getNotifications(1L, 1, 20);
            assertThat(result.getNotifications().get(0).isRead()).isFalse();
        }
    }

    // ── getUnreadCount ────────────────────────────────────────────────────────

    @Test @DisplayName("getUnreadCount returns count from repository")
    void getUnreadCount() {
        given(notificationRepository.countByRecipientIdAndIsReadFalse(1L)).willReturn(5L);
        assertThat(svc.getUnreadCount(1L)).isEqualTo(5L);
    }

    // ── markAsRead ────────────────────────────────────────────────────────────

    @Nested @DisplayName("markAsRead")
    class MarkAsRead {

        @Test @DisplayName("sets isRead=true on the notification")
        void marksAsRead() {
            sampleNotif.setRead(false);
            given(notificationRepository.findByIdAndRecipientId(100L, 1L))
                    .willReturn(Optional.of(sampleNotif));
            given(notificationRepository.save(any())).willReturn(sampleNotif);

            svc.markAsRead(100L, 1L);

            assertThat(sampleNotif.isRead()).isTrue();
            verify(notificationRepository).save(sampleNotif);
        }

        @Test @DisplayName("no-op when notification is already read")
        void noOpAlreadyRead() {
            sampleNotif.setRead(true);
            given(notificationRepository.findByIdAndRecipientId(100L, 1L))
                    .willReturn(Optional.of(sampleNotif));

            svc.markAsRead(100L, 1L);

            verify(notificationRepository, never()).save(any());
        }

        @Test @DisplayName("throws 404 for another user's notification (isolation)")
        void isolatesUsers() {
            given(notificationRepository.findByIdAndRecipientId(100L, 2L))
                    .willReturn(Optional.empty());

            assertThatThrownBy(() -> svc.markAsRead(100L, 2L))
                    .isInstanceOf(ApiException.class)
                    .hasMessageContaining("Notification not found");
        }
    }

    // ── markAllAsRead ─────────────────────────────────────────────────────────

    @Test @DisplayName("markAllAsRead delegates to repository bulk update")
    void markAllAsRead() {
        svc.markAllAsRead(1L);
        verify(notificationRepository).markAllAsRead(1L);
    }
}
