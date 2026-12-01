package com.garagemate.api.domain.offer;

import com.garagemate.api.domain.garage.Garage;
import com.garagemate.api.domain.garage.GarageRepository;
import com.garagemate.api.domain.garage.VerificationStatus;
import com.garagemate.api.domain.offer.dto.*;
import com.garagemate.api.domain.request.AssistanceRequest;
import com.garagemate.api.domain.request.AssistanceRequestRepository;
import com.garagemate.api.domain.request.IssueCategory;
import com.garagemate.api.domain.request.RequestStatus;
import com.garagemate.api.domain.request.Urgency;
import com.garagemate.api.domain.user.User;
import com.garagemate.api.domain.user.UserRepository;
import com.garagemate.api.domain.user.UserRole;
import com.garagemate.api.domain.vehicle.Vehicle;
import com.garagemate.api.exception.ApiException;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
@DisplayName("OfferService")
class OfferServiceTest {

    @Mock private GarageOfferRepository       offerRepository;
    @Mock private AssistanceRequestRepository requestRepository;
    @Mock private GarageRepository            garageRepository;
    @Mock private UserRepository              userRepository;
    @Mock private com.garagemate.api.domain.notification.NotificationService notificationService;

    @InjectMocks private OfferService svc;

    private User customer;
    private User owner;
    private Garage garage;
    private AssistanceRequest broadcastRequest;
    private GarageOffer pendingOffer;
    private GarageOffer otherPendingOffer;

    @BeforeEach
    void setUp() {
        customer = User.builder().id(1L).name("Alice")
                .email("alice@test.com").role(UserRole.USER).build();
        owner = User.builder().id(2L).name("Owner")
                .email("owner@test.com").role(UserRole.GARAGE_OWNER).build();

        Vehicle vehicle = new Vehicle();
        vehicle.setId(10L);
        vehicle.setUser(customer);
        vehicle.setBrand("Toyota"); vehicle.setVehicleModel("Corolla");
        vehicle.setRegistrationNumber("MH12AB1234");
        vehicle.setFuelType("Petrol"); vehicle.setManufacturingYear(2020);

        garage = new Garage();
        garage.setId(20L);
        garage.setOwner(owner);
        garage.setName("Test Garage");
        garage.setPhone("9876543210");
        garage.setAddress("123 Street, Bangalore");
        garage.setLatitude(new BigDecimal("12.9716"));
        garage.setLongitude(new BigDecimal("77.5946"));
        garage.setServiceRadius(10);
        garage.setVerificationStatus(VerificationStatus.APPROVED);
        garage.setAvailable(true);
        garage.setRating(BigDecimal.ZERO);
        garage.setReviewCount(0);
        garage.setVisitingCharge(new BigDecimal("99.00"));
        garage.setServices(new ArrayList<>());
        garage.setSupportedVehicleTypes(new ArrayList<>());
        garage.setImages(new ArrayList<>());
        garage.setServicePricing(new ArrayList<>());
        garage.setVerificationHistory(new ArrayList<>());

        broadcastRequest = new AssistanceRequest();
        broadcastRequest.setId(100L);
        broadcastRequest.setUser(customer);
        broadcastRequest.setVehicle(vehicle);
        broadcastRequest.setIssueCategory(IssueCategory.TYRE_PUNCTURE);
        broadcastRequest.setIssueDescription("Flat tyre");
        broadcastRequest.setLatitude(new BigDecimal("12.9716"));
        broadcastRequest.setLongitude(new BigDecimal("77.5946"));
        broadcastRequest.setAddress("Addr");
        broadcastRequest.setStatus(RequestStatus.BROADCASTED);
        broadcastRequest.setUrgency(Urgency.MEDIUM);
        broadcastRequest.setBookingFee(new BigDecimal("99.00"));
        broadcastRequest.setIssueImages(new ArrayList<>());
        broadcastRequest.setStatusHistory(new ArrayList<>());

        pendingOffer = buildOffer(300L, OfferStatus.PENDING);
        pendingOffer.setExpiresAt(LocalDateTime.now().plusHours(20));

        otherPendingOffer = buildOffer(301L, OfferStatus.PENDING);
        otherPendingOffer.setExpiresAt(LocalDateTime.now().plusHours(20));
    }

    private GarageOffer buildOffer(Long id, OfferStatus status) {
        GarageOffer o = new GarageOffer();
        o.setId(id);
        o.setRequest(broadcastRequest);
        o.setGarage(garage);
        o.setEstimatedArrivalMinutes(15);
        o.setVisitFee(new BigDecimal("200.00"));
        o.setMessage("We can help");
        o.setStatus(status);
        o.setCreatedAt(LocalDateTime.now().minusHours(1));
        o.setUpdatedAt(LocalDateTime.now().minusHours(1));
        return o;
    }

    // ── submitOffer ───────────────────────────────────────────────────────────

    @Nested @DisplayName("submitOffer")
    class SubmitOffer {

        @Test @DisplayName("creates PENDING offer with 24h expiry")
        void createsPendingOffer() {
            given(garageRepository.findByOwnerId(2L)).willReturn(Optional.of(garage));
            given(requestRepository.findById(100L)).willReturn(Optional.of(broadcastRequest));
            given(offerRepository.existsByRequestIdAndGarageId(100L, 20L)).willReturn(false);
            given(offerRepository.save(any())).willAnswer(inv -> {
                GarageOffer o = inv.getArgument(0);
                o.setId(300L);
                return o;
            });
            given(offerRepository.findById(300L)).willReturn(Optional.of(pendingOffer));

            CreateOfferRequest req = new CreateOfferRequest(15, new BigDecimal("200"), "Help");
            OfferDto dto = svc.submitOffer(100L, 2L, req);

            assertThat(dto.get_id()).isEqualTo("300");
            assertThat(dto.getStatus()).isEqualTo(OfferStatus.PENDING);
            // 24h expiry verified on saved entity
            ArgumentCaptor<GarageOffer> captor = ArgumentCaptor.forClass(GarageOffer.class);
            verify(offerRepository).save(captor.capture());
            assertThat(captor.getValue().getExpiresAt())
                    .isAfter(LocalDateTime.now().plusHours(23));
        }

        @Test @DisplayName("first offer moves request BROADCASTED → OFFERS_RECEIVED")
        void firstOfferMovesStatus() {
            given(garageRepository.findByOwnerId(2L)).willReturn(Optional.of(garage));
            given(requestRepository.findById(100L)).willReturn(Optional.of(broadcastRequest));
            given(offerRepository.existsByRequestIdAndGarageId(100L, 20L)).willReturn(false);
            given(offerRepository.save(any())).willAnswer(inv -> {
                GarageOffer o = inv.getArgument(0); o.setId(300L); return o; });
            given(offerRepository.findById(300L)).willReturn(Optional.of(pendingOffer));

            svc.submitOffer(100L, 2L, new CreateOfferRequest(15, new BigDecimal("200"), null));

            assertThat(broadcastRequest.getStatus())
                    .isEqualTo(RequestStatus.OFFERS_RECEIVED);
            assertThat(broadcastRequest.getStatusHistory())
                    .anyMatch(h -> "First offer received".equals(h.getNotes()));
        }

        @Test @DisplayName("rejects unapproved garage (403)")
        void unapprovedGarageRejected() {
            garage.setVerificationStatus(VerificationStatus.PENDING);
            given(garageRepository.findByOwnerId(2L)).willReturn(Optional.of(garage));

            assertThatThrownBy(() -> svc.submitOffer(100L, 2L,
                    new CreateOfferRequest(15, new BigDecimal("200"), null)))
                    .isInstanceOf(ApiException.class)
                    .hasMessageContaining("approved");
        }

        @Test @DisplayName("rejects unavailable garage (403)")
        void unavailableGarageRejected() {
            garage.setAvailable(false);
            given(garageRepository.findByOwnerId(2L)).willReturn(Optional.of(garage));

            assertThatThrownBy(() -> svc.submitOffer(100L, 2L,
                    new CreateOfferRequest(15, new BigDecimal("200"), null)))
                    .isInstanceOf(ApiException.class)
                    .hasMessageContaining("unavailable");
        }

        @Test @DisplayName("rejects offer on non-broadcast request (400)")
        void nonBroadcastRequestRejected() {
            broadcastRequest.setStatus(RequestStatus.DRAFT);
            given(garageRepository.findByOwnerId(2L)).willReturn(Optional.of(garage));
            given(requestRepository.findById(100L)).willReturn(Optional.of(broadcastRequest));

            assertThatThrownBy(() -> svc.submitOffer(100L, 2L,
                    new CreateOfferRequest(15, new BigDecimal("200"), null)))
                    .isInstanceOf(ApiException.class)
                    .hasMessageContaining("not accepting offers");
        }

        @Test @DisplayName("rejects duplicate offer (400)")
        void duplicateOfferRejected() {
            given(garageRepository.findByOwnerId(2L)).willReturn(Optional.of(garage));
            given(requestRepository.findById(100L)).willReturn(Optional.of(broadcastRequest));
            given(offerRepository.existsByRequestIdAndGarageId(100L, 20L)).willReturn(true);

            assertThatThrownBy(() -> svc.submitOffer(100L, 2L,
                    new CreateOfferRequest(15, new BigDecimal("200"), null)))
                    .isInstanceOf(ApiException.class)
                    .hasMessageContaining("already submitted");
        }

        @Test @DisplayName("throws 404 for unknown request")
        void unknownRequest() {
            given(garageRepository.findByOwnerId(2L)).willReturn(Optional.of(garage));
            given(requestRepository.findById(999L)).willReturn(Optional.empty());

            assertThatThrownBy(() -> svc.submitOffer(999L, 2L,
                    new CreateOfferRequest(15, new BigDecimal("200"), null)))
                    .isInstanceOf(ApiException.class)
                    .hasMessageContaining("Request not found");
        }
    }

    // ── getOffersForRequest ──────────────────────────────────────────────────

    @Nested @DisplayName("getOffersForRequest")
    class GetOffers {

        @Test @DisplayName("owner sees their request's offers")
        void ownerSeesOffers() {
            given(requestRepository.findById(100L)).willReturn(Optional.of(broadcastRequest));
            given(offerRepository.expireRequestOffers(eq(100L), any())).willReturn(0);
            given(offerRepository.findByRequestIdOrderByCreatedAtDesc(100L))
                    .willReturn(List.of(pendingOffer));

            List<OfferDto> dtos = svc.getOffersForRequest(100L, 1L, "USER");

            assertThat(dtos).hasSize(1);
            assertThat(dtos.get(0).get_id()).isEqualTo("300");
            assertThat(dtos.get(0).getGarageId().get_id()).isEqualTo("20");
            assertThat(dtos.get(0).getGarageId().getName()).isEqualTo("Test Garage");
        }

        @Test @DisplayName("admin can view any request's offers")
        void adminSeesOffers() {
            given(requestRepository.findById(100L)).willReturn(Optional.of(broadcastRequest));
            given(offerRepository.expireRequestOffers(eq(100L), any())).willReturn(0);
            given(offerRepository.findByRequestIdOrderByCreatedAtDesc(100L))
                    .willReturn(List.of(pendingOffer));

            assertThat(svc.getOffersForRequest(100L, 99L, "ADMIN")).hasSize(1);
        }

        @Test @DisplayName("unrelated user gets 403")
        void unrelatedUserDenied() {
            given(requestRepository.findById(100L)).willReturn(Optional.of(broadcastRequest));

            assertThatThrownBy(() -> svc.getOffersForRequest(100L, 5L, "USER"))
                    .isInstanceOf(ApiException.class)
                    .hasMessageContaining("Access denied");
        }

        @Test @DisplayName("inline expiry runs before returning offers")
        void inlineExpiryRuns() {
            given(requestRepository.findById(100L)).willReturn(Optional.of(broadcastRequest));
            given(offerRepository.expireRequestOffers(eq(100L), any())).willReturn(2);
            given(offerRepository.findByRequestIdOrderByCreatedAtDesc(100L))
                    .willReturn(List.of());

            svc.getOffersForRequest(100L, 1L, "USER");
            verify(offerRepository).expireRequestOffers(eq(100L), any());
        }
    }

    // ── acceptOffer ───────────────────────────────────────────────────────────

    @Nested @DisplayName("acceptOffer")
    class AcceptOffer {

        @Test @DisplayName("accepts offer, rejects others, request → GARAGE_SELECTED")
        void acceptsAtomically() {
            broadcastRequest.setStatus(RequestStatus.OFFERS_RECEIVED);
            given(offerRepository.findById(300L)).willReturn(Optional.of(pendingOffer));
            given(offerRepository.expireRequestOffers(eq(100L), any())).willReturn(0);
            given(requestRepository.findById(100L)).willReturn(Optional.of(broadcastRequest));
            given(offerRepository.findByRequestIdAndStatusAndIdNot(
                    eq(100L), eq(OfferStatus.PENDING), eq(300L)))
                    .willReturn(List.of(otherPendingOffer));
            given(requestRepository.save(any())).willAnswer(inv -> inv.getArgument(0));

            AcceptOfferResponse resp = svc.acceptOffer(300L, 1L);

            // Offer accepted
            assertThat(resp.getOffer().getStatus()).isEqualTo(OfferStatus.ACCEPTED);
            assertThat(pendingOffer.getAcceptedAt()).isNotNull();

            // Other offer rejected
            assertThat(otherPendingOffer.getStatus()).isEqualTo(OfferStatus.REJECTED);
            assertThat(otherPendingOffer.getRejectedAt()).isNotNull();

            // Request updated
            assertThat(broadcastRequest.getStatus()).isEqualTo(RequestStatus.GARAGE_SELECTED);
            assertThat(broadcastRequest.getGarage()).isEqualTo(garage);
            assertThat(broadcastRequest.getStatusHistory())
                    .anyMatch(h -> h.getNotes() != null
                            && h.getNotes().contains("User selected offer from Test Garage"));
        }

        @Test @DisplayName("non-pending offer cannot be accepted (400)")
        void nonPendingRejected() {
            pendingOffer.setStatus(OfferStatus.REJECTED);
            given(offerRepository.findById(300L)).willReturn(Optional.of(pendingOffer));
            given(offerRepository.expireRequestOffers(eq(100L), any())).willReturn(0);

            assertThatThrownBy(() -> svc.acceptOffer(300L, 1L))
                    .isInstanceOf(ApiException.class)
                    .hasMessageContaining("no longer available");
        }

        @Test @DisplayName("expired offer is marked EXPIRED and rejected (400)")
        void expiredOfferRejected() {
            pendingOffer.setExpiresAt(LocalDateTime.now().minusHours(1));
            given(offerRepository.findById(300L)).willReturn(Optional.of(pendingOffer));
            given(offerRepository.expireRequestOffers(eq(100L), any())).willReturn(0);

            assertThatThrownBy(() -> svc.acceptOffer(300L, 1L))
                    .isInstanceOf(ApiException.class)
                    .hasMessageContaining("expired");
            assertThat(pendingOffer.getStatus()).isEqualTo(OfferStatus.EXPIRED);
        }

        @Test @DisplayName("non-owner user gets 403")
        void nonOwnerDenied() {
            broadcastRequest.setStatus(RequestStatus.OFFERS_RECEIVED);
            given(offerRepository.findById(300L)).willReturn(Optional.of(pendingOffer));
            given(offerRepository.expireRequestOffers(eq(100L), any())).willReturn(0);
            given(requestRepository.findById(100L)).willReturn(Optional.of(broadcastRequest));

            assertThatThrownBy(() -> svc.acceptOffer(300L, 5L))
                    .isInstanceOf(ApiException.class)
                    .hasMessageContaining("Access denied");
        }

        @Test @DisplayName("request no longer accepting offers (400)")
        void requestNotAccepting() {
            broadcastRequest.setStatus(RequestStatus.GARAGE_ACCEPTED);
            given(offerRepository.findById(300L)).willReturn(Optional.of(pendingOffer));
            given(offerRepository.expireRequestOffers(eq(100L), any())).willReturn(0);
            given(requestRepository.findById(100L)).willReturn(Optional.of(broadcastRequest));

            assertThatThrownBy(() -> svc.acceptOffer(300L, 1L))
                    .isInstanceOf(ApiException.class)
                    .hasMessageContaining("no longer accepting offers");
        }
    }

    // ── withdrawOffer ─────────────────────────────────────────────────────────

    @Nested @DisplayName("withdrawOffer")
    class WithdrawOffer {

        @Test @DisplayName("withdraws own pending offer")
        void withdrawsPending() {
            given(garageRepository.findByOwnerId(2L)).willReturn(Optional.of(garage));
            given(offerRepository.findByIdAndGarageId(300L, 20L))
                    .willReturn(Optional.of(pendingOffer));
            given(offerRepository.save(any())).willAnswer(inv -> inv.getArgument(0));

            OfferDto dto = svc.withdrawOffer(300L, 2L);

            assertThat(dto.getStatus()).isEqualTo(OfferStatus.WITHDRAWN);
            assertThat(pendingOffer.getWithdrawnAt()).isNotNull();
        }

        @Test @DisplayName("non-pending offer cannot be withdrawn (400)")
        void nonPendingCannotWithdraw() {
            pendingOffer.setStatus(OfferStatus.ACCEPTED);
            given(garageRepository.findByOwnerId(2L)).willReturn(Optional.of(garage));
            given(offerRepository.findByIdAndGarageId(300L, 20L))
                    .willReturn(Optional.of(pendingOffer));

            assertThatThrownBy(() -> svc.withdrawOffer(300L, 2L))
                    .isInstanceOf(ApiException.class)
                    .hasMessageContaining("Only pending");
        }

        @Test @DisplayName("other garage's offer → 404 (ownership)")
        void otherGarageOfferHidden() {
            given(garageRepository.findByOwnerId(2L)).willReturn(Optional.of(garage));
            given(offerRepository.findByIdAndGarageId(300L, 20L))
                    .willReturn(Optional.empty());

            assertThatThrownBy(() -> svc.withdrawOffer(300L, 2L))
                    .isInstanceOf(ApiException.class)
                    .hasMessageContaining("Offer not found");
        }
    }

    // ── getMyOffers ───────────────────────────────────────────────────────────

    @Nested @DisplayName("getMyOffers")
    class GetMyOffers {

        @Test @DisplayName("returns garage's offers with populated request")
        void returnsOwnOffers() {
            given(garageRepository.findByOwnerId(2L)).willReturn(Optional.of(garage));
            given(offerRepository.findByGarageIdOrderByCreatedAtDesc(20L))
                    .willReturn(List.of(pendingOffer));

            List<OfferDto> dtos = svc.getMyOffers(2L, null);

            assertThat(dtos).hasSize(1);
            assertThat(dtos.get(0).getRequest()).isNotNull();
            assertThat(dtos.get(0).getRequest().get_id()).isEqualTo("100");
            assertThat(dtos.get(0).getRequestId()).isEqualTo("100");
        }

        @Test @DisplayName("status filter is applied")
        void statusFilterApplied() {
            given(garageRepository.findByOwnerId(2L)).willReturn(Optional.of(garage));
            given(offerRepository.findByGarageIdAndStatusOrderByCreatedAtDesc(
                    20L, OfferStatus.PENDING)).willReturn(List.of(pendingOffer));

            List<OfferDto> dtos = svc.getMyOffers(2L, "PENDING");
            assertThat(dtos).hasSize(1);
        }

        @Test @DisplayName("invalid status filter → 400")
        void invalidStatusFilter() {
            given(garageRepository.findByOwnerId(2L)).willReturn(Optional.of(garage));

            assertThatThrownBy(() -> svc.getMyOffers(2L, "NOT_A_STATUS"))
                    .isInstanceOf(ApiException.class)
                    .hasMessageContaining("Invalid status");
        }
    }
}
