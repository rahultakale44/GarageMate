package com.garagemate.api.websocket;

import com.garagemate.api.domain.garage.Garage;
import com.garagemate.api.domain.garage.GarageRepository;
import com.garagemate.api.domain.request.AssistanceRequest;
import com.garagemate.api.domain.request.AssistanceRequestRepository;
import com.garagemate.api.domain.request.RequestStatus;
import com.garagemate.api.domain.user.User;
import com.garagemate.api.domain.user.UserRole;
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

import java.math.BigDecimal;
import java.util.Optional;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.BDDMockito.given;

@ExtendWith(MockitoExtension.class)
@DisplayName("WebSocketSubscriptionGuard")
class WebSocketSubscriptionGuardTest {

    @Mock private AssistanceRequestRepository requestRepository;
    @Mock private GarageRepository garageRepository;

    @InjectMocks private WebSocketSubscriptionGuard guard;

    private User requestUser;
    private User garageOwner;
    private Garage garage;
    private AssistanceRequest request;

    @BeforeEach
    void setUp() {
        requestUser = User.builder().id(1L).name("Alice")
                .email("a@t.com").role(UserRole.USER).build();
        garageOwner = User.builder().id(2L).name("Owner")
                .email("o@t.com").role(UserRole.GARAGE_OWNER).build();

        garage = new Garage();
        garage.setId(20L);
        garage.setOwner(garageOwner);
        garage.setName("Quick Fix");
        garage.setPhone("9876543210");
        garage.setAddress("123 Main St");
        garage.setCity("Mumbai");
        garage.setState("MH");
        garage.setPincode("400001");
        garage.setLatitude(new BigDecimal("12.97"));
        garage.setLongitude(new BigDecimal("77.59"));
        garage.setServiceRadius(10);
        garage.setVerificationStatus(
                com.garagemate.api.domain.garage.VerificationStatus.APPROVED);
        garage.setAvailable(true);
        garage.setRating(BigDecimal.ZERO);
        garage.setReviewCount(0);
        garage.setVisitingCharge(new BigDecimal("99.00"));
        garage.setServices(new java.util.ArrayList<>());
        garage.setSupportedVehicleTypes(new java.util.ArrayList<>());
        garage.setImages(new java.util.ArrayList<>());
        garage.setServicePricing(new java.util.ArrayList<>());
        garage.setVerificationHistory(new java.util.ArrayList<>());

        request = new AssistanceRequest();
        request.setId(100L);
        request.setUser(requestUser);
        request.setGarage(garage);
        request.setStatus(RequestStatus.MECHANIC_ON_THE_WAY);
        request.setIssueImages(new java.util.ArrayList<>());
        request.setStatusHistory(new java.util.ArrayList<>());
    }

    private Message<?> subscribeMessage(String destination, StompPrincipal principal) {
        StompHeaderAccessor acc = StompHeaderAccessor.create(StompCommand.SUBSCRIBE);
        acc.setDestination(destination);
        acc.setUser(principal);
        acc.setLeaveMutable(true);
        return MessageBuilder.createMessage(new byte[0], acc.getMessageHeaders());
    }

    // ── /topic/request/{id} ──────────────────────────────────────────────────

    @Nested @DisplayName("/topic/request/{id}")
    class RequestTopic {

        @Test @DisplayName("request's user can subscribe")
        void requestUserCanSubscribe() {
            given(requestRepository.findById(100L)).willReturn(Optional.of(request));
            var principal = new StompPrincipal(1L, UserRole.USER, "a@t.com");

            assertThatCode(() -> guard.preSend(
                    subscribeMessage("/topic/request/100", principal), null))
                    .doesNotThrowAnyException();
        }

        @Test @DisplayName("garage owner of assigned garage can subscribe")
        void garageOwnerCanSubscribe() {
            given(requestRepository.findById(100L)).willReturn(Optional.of(request));
            var principal = new StompPrincipal(2L, UserRole.GARAGE_OWNER, "o@t.com");

            assertThatCode(() -> guard.preSend(
                    subscribeMessage("/topic/request/100", principal), null))
                    .doesNotThrowAnyException();
        }

        @Test @DisplayName("ADMIN can subscribe to any request")
        void adminCanSubscribe() {
            given(requestRepository.findById(100L)).willReturn(Optional.of(request));
            var principal = new StompPrincipal(99L, UserRole.ADMIN, "admin@t.com");

            assertThatCode(() -> guard.preSend(
                    subscribeMessage("/topic/request/100", principal), null))
                    .doesNotThrowAnyException();
        }

        @Test @DisplayName("unrelated user is denied — private destination isolation")
        void unrelatedUserDenied() {
            given(requestRepository.findById(100L)).willReturn(Optional.of(request));
            var principal = new StompPrincipal(99L, UserRole.USER, "other@t.com");

            assertThatThrownBy(() -> guard.preSend(
                    subscribeMessage("/topic/request/100", principal), null))
                    .isInstanceOf(MessagingException.class)
                    .hasMessageContaining("Access denied");
        }

        @Test @DisplayName("non-existent request is rejected")
        void nonExistentRequest() {
            given(requestRepository.findById(999L)).willReturn(Optional.empty());
            var principal = new StompPrincipal(1L, UserRole.USER, "a@t.com");

            assertThatThrownBy(() -> guard.preSend(
                    subscribeMessage("/topic/request/999", principal), null))
                    .isInstanceOf(MessagingException.class)
                    .hasMessageContaining("Request not found");
        }
    }

    // ── /topic/role/{ROLE} ───────────────────────────────────────────────────

    @Nested @DisplayName("/topic/role/{ROLE}")
    class RoleTopic {

        @Test @DisplayName("USER can subscribe to their own role")
        void userCanSubscribeToUserRole() {
            var principal = new StompPrincipal(1L, UserRole.USER, "a@t.com");

            assertThatCode(() -> guard.preSend(
                    subscribeMessage("/topic/role/USER", principal), null))
                    .doesNotThrowAnyException();
        }

        @Test @DisplayName("GARAGE_OWNER cannot subscribe to USER role")
        void garageOwnerCannotSubscribeToUserRole() {
            var principal = new StompPrincipal(2L, UserRole.GARAGE_OWNER, "o@t.com");

            assertThatThrownBy(() -> guard.preSend(
                    subscribeMessage("/topic/role/USER", principal), null))
                    .isInstanceOf(MessagingException.class)
                    .hasMessageContaining("Access denied");
        }

        @Test @DisplayName("ADMIN can subscribe to any role")
        void adminCanSubscribeToAnyRole() {
            var principal = new StompPrincipal(99L, UserRole.ADMIN, "admin@t.com");

            assertThatCode(() -> guard.preSend(
                    subscribeMessage("/topic/role/USER", principal), null))
                    .doesNotThrowAnyException();
        }
    }

    // ── /user/{id}/queue/** ───────────────────────────────────────────────────

    @Nested @DisplayName("/user/{id}/queue/**")
    class UserQueueTopic {

        @Test @DisplayName("user can subscribe to their own explicit queue")
        void ownerCanSubscribe() {
            var principal = new StompPrincipal(1L, UserRole.USER, "a@t.com");

            assertThatCode(() -> guard.preSend(
                    subscribeMessage("/user/1/queue/events", principal), null))
                    .doesNotThrowAnyException();
        }

        @Test @DisplayName("user cannot subscribe to another user's explicit queue")
        void cannotSubscribeToOtherUserQueue() {
            var principal = new StompPrincipal(1L, UserRole.USER, "a@t.com");

            assertThatThrownBy(() -> guard.preSend(
                    subscribeMessage("/user/2/queue/events", principal), null))
                    .isInstanceOf(MessagingException.class)
                    .hasMessageContaining("Access denied");
        }

        @Test @DisplayName("ADMIN can subscribe to any user's queue")
        void adminCanSubscribeToAnyQueue() {
            var principal = new StompPrincipal(99L, UserRole.ADMIN, "admin@t.com");

            assertThatCode(() -> guard.preSend(
                    subscribeMessage("/user/1/queue/events", principal), null))
                    .doesNotThrowAnyException();
        }
    }

    // ── SUBSCRIBE without principal ──────────────────────────────────────────

    @Test @DisplayName("SUBSCRIBE to request topic without principal → rejected")
    void noPrincipalRejected() {
        StompHeaderAccessor acc = StompHeaderAccessor.create(StompCommand.SUBSCRIBE);
        acc.setDestination("/topic/request/100");
        acc.setLeaveMutable(true);
        Message<?> msg = MessageBuilder.createMessage(new byte[0], acc.getMessageHeaders());

        assertThatThrownBy(() -> guard.preSend(msg, null))
                .isInstanceOf(MessagingException.class);
    }
}
