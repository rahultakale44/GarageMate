package com.garagemate.api.domain.subscription;

import com.garagemate.api.domain.user.User;
import com.garagemate.api.domain.user.UserRole;
import com.garagemate.api.exception.ApiException;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.BDDMockito.given;

@ExtendWith(MockitoExtension.class)
@DisplayName("SubscriptionEntitlementService")
class SubscriptionEntitlementServiceTest {

    @Mock private SubscriptionRepository subscriptionRepository;

    @InjectMocks private SubscriptionEntitlementService svc;

    private User user;
    private User garageOwner;
    private Subscription driverProActive;
    private Subscription partnerProActive;
    private Subscription partnerBizActive;
    private Subscription expiredActive;

    @BeforeEach
    void setUp() {
        user = User.builder().id(1L).name("Alice")
                .email("alice@test.com").role(UserRole.USER).build();
        garageOwner = User.builder().id(2L).name("Owner")
                .email("owner@test.com").role(UserRole.GARAGE_OWNER).build();

        driverProActive = Subscription.builder()
                .id(100L).user(user).userRole(UserRole.USER)
                .plan(SubscriptionPlan.DRIVER_PRO)
                .status(SubscriptionStatus.ACTIVE)
                .billingCycle(BillingCycle.MONTHLY)
                .amount(new BigDecimal("199.00"))
                .startsAt(LocalDateTime.now().minusDays(5))
                .expiresAt(LocalDateTime.now().plusDays(25))
                .build();

        partnerProActive = Subscription.builder()
                .id(200L).user(garageOwner).userRole(UserRole.GARAGE_OWNER)
                .plan(SubscriptionPlan.PARTNER_PRO)
                .status(SubscriptionStatus.ACTIVE)
                .billingCycle(BillingCycle.MONTHLY)
                .amount(new BigDecimal("499.00"))
                .startsAt(LocalDateTime.now().minusDays(5))
                .expiresAt(LocalDateTime.now().plusDays(25))
                .build();

        partnerBizActive = Subscription.builder()
                .id(201L).user(garageOwner).userRole(UserRole.GARAGE_OWNER)
                .plan(SubscriptionPlan.PARTNER_BUSINESS)
                .status(SubscriptionStatus.ACTIVE)
                .billingCycle(BillingCycle.MONTHLY)
                .amount(new BigDecimal("1499.00"))
                .startsAt(LocalDateTime.now().minusDays(5))
                .expiresAt(LocalDateTime.now().plusDays(25))
                .build();

        // Status=ACTIVE but expiresAt is in the past → isActive() = false
        expiredActive = Subscription.builder()
                .id(300L).user(user).userRole(UserRole.USER)
                .plan(SubscriptionPlan.DRIVER_PRO)
                .status(SubscriptionStatus.ACTIVE)
                .billingCycle(BillingCycle.MONTHLY)
                .amount(new BigDecimal("199.00"))
                .startsAt(LocalDateTime.now().minusMonths(2))
                .expiresAt(LocalDateTime.now().minusDays(5))  // already expired
                .build();
    }

    // ── requireProSubscription ────────────────────────────────────────────────

    @Nested @DisplayName("requireProSubscription")
    class RequireProSubscription {

        @Test @DisplayName("DRIVER_PRO passes")
        void driverProPasses() {
            given(subscriptionRepository.findFirstByUserIdAndStatusOrderByCreatedAtDesc(
                    1L, SubscriptionStatus.ACTIVE)).willReturn(Optional.of(driverProActive));

            assertThatCode(() -> svc.requireProSubscription(1L))
                    .doesNotThrowAnyException();
        }

        @Test @DisplayName("PARTNER_PRO passes")
        void partnerProPasses() {
            given(subscriptionRepository.findFirstByUserIdAndStatusOrderByCreatedAtDesc(
                    2L, SubscriptionStatus.ACTIVE)).willReturn(Optional.of(partnerProActive));

            assertThatCode(() -> svc.requireProSubscription(2L))
                    .doesNotThrowAnyException();
        }

        @Test @DisplayName("PARTNER_BUSINESS passes")
        void partnerBusinessPasses() {
            given(subscriptionRepository.findFirstByUserIdAndStatusOrderByCreatedAtDesc(
                    2L, SubscriptionStatus.ACTIVE)).willReturn(Optional.of(partnerBizActive));

            assertThatCode(() -> svc.requireProSubscription(2L))
                    .doesNotThrowAnyException();
        }

        @Test @DisplayName("no subscription → 403")
        void noSubscriptionBlocks() {
            given(subscriptionRepository.findFirstByUserIdAndStatusOrderByCreatedAtDesc(
                    1L, SubscriptionStatus.ACTIVE)).willReturn(Optional.empty());

            assertThatThrownBy(() -> svc.requireProSubscription(1L))
                    .isInstanceOf(ApiException.class)
                    .hasMessageContaining("Pro subscription");
        }

        @Test @DisplayName("expired subscription (expiresAt in past) blocks even with ACTIVE status")
        void expiredSubscriptionBlocks() {
            given(subscriptionRepository.findFirstByUserIdAndStatusOrderByCreatedAtDesc(
                    1L, SubscriptionStatus.ACTIVE)).willReturn(Optional.of(expiredActive));

            // expiredActive.isActive() = false (past expiresAt)
            assertThatThrownBy(() -> svc.requireProSubscription(1L))
                    .isInstanceOf(ApiException.class)
                    .hasMessageContaining("Pro subscription");
        }
    }

    // ── requirePartnerSubscription ────────────────────────────────────────────

    @Nested @DisplayName("requirePartnerSubscription")
    class RequirePartnerSubscription {

        @Test @DisplayName("GARAGE_OWNER + PARTNER_PRO passes")
        void partnerProPasses() {
            given(subscriptionRepository.findFirstByUserIdAndStatusOrderByCreatedAtDesc(
                    2L, SubscriptionStatus.ACTIVE)).willReturn(Optional.of(partnerProActive));

            assertThatCode(() -> svc.requirePartnerSubscription(2L, UserRole.GARAGE_OWNER))
                    .doesNotThrowAnyException();
        }

        @Test @DisplayName("GARAGE_OWNER + PARTNER_BUSINESS passes")
        void partnerBizPasses() {
            given(subscriptionRepository.findFirstByUserIdAndStatusOrderByCreatedAtDesc(
                    2L, SubscriptionStatus.ACTIVE)).willReturn(Optional.of(partnerBizActive));

            assertThatCode(() -> svc.requirePartnerSubscription(2L, UserRole.GARAGE_OWNER))
                    .doesNotThrowAnyException();
        }

        @Test @DisplayName("USER role → 403 (not a garage owner)")
        void userRoleBlocks() {
            assertThatThrownBy(() -> svc.requirePartnerSubscription(1L, UserRole.USER))
                    .isInstanceOf(ApiException.class)
                    .hasMessageContaining("garage owners");
        }
    }

    // ── requireDriverProSubscription ─────────────────────────────────────────

    @Nested @DisplayName("requireDriverProSubscription")
    class RequireDriverProSubscription {

        @Test @DisplayName("USER + DRIVER_PRO passes")
        void driverProPasses() {
            given(subscriptionRepository.findFirstByUserIdAndStatusOrderByCreatedAtDesc(
                    1L, SubscriptionStatus.ACTIVE)).willReturn(Optional.of(driverProActive));

            assertThatCode(() -> svc.requireDriverProSubscription(1L, UserRole.USER))
                    .doesNotThrowAnyException();
        }

        @Test @DisplayName("GARAGE_OWNER role → 403")
        void garageOwnerRoleBlocks() {
            assertThatThrownBy(() -> svc.requireDriverProSubscription(2L, UserRole.GARAGE_OWNER))
                    .isInstanceOf(ApiException.class)
                    .hasMessageContaining("drivers");
        }

        @Test @DisplayName("no DRIVER_PRO → 403")
        void noDriverProBlocks() {
            given(subscriptionRepository.findFirstByUserIdAndStatusOrderByCreatedAtDesc(
                    1L, SubscriptionStatus.ACTIVE)).willReturn(Optional.empty());

            assertThatThrownBy(() -> svc.requireDriverProSubscription(1L, UserRole.USER))
                    .isInstanceOf(ApiException.class)
                    .hasMessageContaining("Driver Pro");
        }
    }

    // ── isProUser ─────────────────────────────────────────────────────────────

    @Nested @DisplayName("isProUser")
    class IsProUser {

        @Test @DisplayName("active DRIVER_PRO → true")
        void driverProIsProUser() {
            given(subscriptionRepository.findFirstByUserIdAndStatusOrderByCreatedAtDesc(
                    1L, SubscriptionStatus.ACTIVE)).willReturn(Optional.of(driverProActive));

            assertThat(svc.isProUser(1L)).isTrue();
        }

        @Test @DisplayName("no subscription → false")
        void noSubscriptionNotProUser() {
            given(subscriptionRepository.findFirstByUserIdAndStatusOrderByCreatedAtDesc(
                    1L, SubscriptionStatus.ACTIVE)).willReturn(Optional.empty());

            assertThat(svc.isProUser(1L)).isFalse();
        }

        @Test @DisplayName("expired subscription → false")
        void expiredNotProUser() {
            given(subscriptionRepository.findFirstByUserIdAndStatusOrderByCreatedAtDesc(
                    1L, SubscriptionStatus.ACTIVE)).willReturn(Optional.of(expiredActive));

            assertThat(svc.isProUser(1L)).isFalse();
        }
    }
}
