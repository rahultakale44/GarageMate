package com.garagemate.api.domain.quotation;

import com.garagemate.api.domain.garage.Garage;
import com.garagemate.api.domain.garage.GarageRepository;
import com.garagemate.api.domain.garage.VerificationStatus;
import com.garagemate.api.domain.notification.NotificationService;
import com.garagemate.api.domain.quotation.dto.CreateQuotationRequest;
import com.garagemate.api.domain.quotation.dto.QuotationDto;
import com.garagemate.api.domain.quotation.dto.RejectQuotationRequest;
import com.garagemate.api.domain.request.AssistanceRequest;
import com.garagemate.api.domain.request.AssistanceRequestRepository;
import com.garagemate.api.domain.request.IssueCategory;
import com.garagemate.api.domain.request.RequestStatus;
import com.garagemate.api.domain.request.Urgency;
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
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
@DisplayName("QuotationService")
class QuotationServiceTest {

    @Mock private QuotationRepository         quotationRepository;
    @Mock private AssistanceRequestRepository requestRepository;
    @Mock private GarageRepository            garageRepository;
    @Mock private NotificationService         notificationService;

    @InjectMocks private QuotationService svc;

    private User user;
    private User garageOwner;
    private Garage garage;
    private AssistanceRequest inspectionRequest;
    private Quotation sentQuotation;
    private Quotation draftQuotation;

    @BeforeEach
    void setUp() {
        user = User.builder().id(1L).name("Alice")
                .email("alice@test.com").role(UserRole.USER).build();
        garageOwner = User.builder().id(2L).name("Owner")
                .email("owner@test.com").role(UserRole.GARAGE_OWNER).build();

        garage = new Garage();
        garage.setId(20L);
        garage.setOwner(garageOwner);
        garage.setName("Quick Fix Garage");
        garage.setPhone("9876543210");
        garage.setAddress("123 Main St");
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

        inspectionRequest = new AssistanceRequest();
        inspectionRequest.setId(100L);
        inspectionRequest.setUser(user);
        inspectionRequest.setGarage(garage);
        inspectionRequest.setIssueCategory(IssueCategory.ENGINE_OVERHEATING);
        inspectionRequest.setIssueDescription("Engine makes noise");
        inspectionRequest.setLatitude(new BigDecimal("12.9716"));
        inspectionRequest.setLongitude(new BigDecimal("77.5946"));
        inspectionRequest.setAddress("Test Location");
        inspectionRequest.setStatus(RequestStatus.INSPECTION_STARTED);
        inspectionRequest.setUrgency(Urgency.MEDIUM);
        inspectionRequest.setBookingFee(new BigDecimal("99.00"));
        inspectionRequest.setIssueImages(new ArrayList<>());
        inspectionRequest.setStatusHistory(new ArrayList<>());

        sentQuotation = Quotation.builder()
                .id(500L)
                .request(inspectionRequest)
                .garage(garage)
                .user(user)
                .inspectionNotes("Full inspection done — engine needs new valves")
                .labourCharge(new BigDecimal("1500.00"))
                .visitingCharge(new BigDecimal("99.00"))
                .tax(new BigDecimal("100.00"))
                .discount(BigDecimal.ZERO)
                .estimatedRepairTime("4 hours")
                .totalAmount(new BigDecimal("1699.00"))
                .validUntil(LocalDateTime.now().plusHours(24))
                .status(QuotationStatus.SENT)
                .build();
        sentQuotation.setParts(new ArrayList<>());

        draftQuotation = Quotation.builder()
                .id(501L)
                .request(inspectionRequest)
                .garage(garage)
                .user(user)
                .inspectionNotes("Preliminary inspection notes — needs more checks")
                .labourCharge(new BigDecimal("1200.00"))
                .visitingCharge(new BigDecimal("99.00"))
                .tax(BigDecimal.ZERO)
                .discount(BigDecimal.ZERO)
                .estimatedRepairTime("3 hours")
                .totalAmount(new BigDecimal("1299.00"))
                .validUntil(LocalDateTime.now().plusHours(24))
                .status(QuotationStatus.DRAFT)
                .build();
        draftQuotation.setParts(new ArrayList<>());
    }

    // ── Helper: build a CreateQuotationRequest ─────────────────────────────

    private CreateQuotationRequest buildCreateReq() {
        return new CreateQuotationRequest(
                "100",
                "Full engine inspection completed — valves worn out",
                new BigDecimal("1500.00"),
                new BigDecimal("99.00"),
                List.of(new CreateQuotationRequest.PartEntry("Valve Kit", 2, new BigDecimal("200.00"))),
                new BigDecimal("100.00"),
                BigDecimal.ZERO,
                "4 hours",
                "Standard repair warranty",
                null
        );
    }

    // ── createQuotation ────────────────────────────────────────────────────

    @Nested @DisplayName("createQuotation")
    class CreateQuotation {

        @Test @DisplayName("creates quotation with server-calculated total")
        void createsQuotationWithCorrectTotal() {
            given(garageRepository.findByOwnerId(2L)).willReturn(Optional.of(garage));
            given(requestRepository.findByIdAndGarageId(100L, 20L))
                    .willReturn(Optional.of(inspectionRequest));
            given(quotationRepository.existsByRequestIdAndGarageId(100L, 20L))
                    .willReturn(false);
            given(quotationRepository.save(any())).willAnswer(inv -> {
                Quotation q = inv.getArgument(0);
                q.setId(500L);
                return q;
            });

            QuotationDto result = svc.createQuotation(2L, buildCreateReq());

            // labour(1500) + visiting(99) + parts(2*200=400) + tax(100) - discount(0) = 2099
            assertThat(result.getTotalAmount()).isEqualByComparingTo("2099.00");
            assertThat(result.getStatus()).isEqualTo(QuotationStatus.DRAFT);
            assertThat(result.get_id()).isEqualTo("500");
        }

        @Test @DisplayName("MECHANIC_ARRIVED status also allowed for create")
        void mechanicArrivedStatusAllowed() {
            inspectionRequest.setStatus(RequestStatus.MECHANIC_ARRIVED);
            given(garageRepository.findByOwnerId(2L)).willReturn(Optional.of(garage));
            given(requestRepository.findByIdAndGarageId(100L, 20L))
                    .willReturn(Optional.of(inspectionRequest));
            given(quotationRepository.existsByRequestIdAndGarageId(100L, 20L))
                    .willReturn(false);
            given(quotationRepository.save(any())).willAnswer(inv -> {
                Quotation q = inv.getArgument(0);
                q.setId(502L);
                return q;
            });

            QuotationDto result = svc.createQuotation(2L, buildCreateReq());
            assertThat(result).isNotNull();
        }

        @Test @DisplayName("rejects wrong request status")
        void rejectsWrongStatus() {
            inspectionRequest.setStatus(RequestStatus.GARAGE_ACCEPTED);
            given(garageRepository.findByOwnerId(2L)).willReturn(Optional.of(garage));
            given(requestRepository.findByIdAndGarageId(100L, 20L))
                    .willReturn(Optional.of(inspectionRequest));

            assertThatThrownBy(() -> svc.createQuotation(2L, buildCreateReq()))
                    .isInstanceOf(ApiException.class)
                    .hasMessageContaining("Cannot create quotation");
        }

        @Test @DisplayName("prevents duplicate quotation for same request+garage")
        void preventsDuplicate() {
            given(garageRepository.findByOwnerId(2L)).willReturn(Optional.of(garage));
            given(requestRepository.findByIdAndGarageId(100L, 20L))
                    .willReturn(Optional.of(inspectionRequest));
            given(quotationRepository.existsByRequestIdAndGarageId(100L, 20L))
                    .willReturn(true);

            assertThatThrownBy(() -> svc.createQuotation(2L, buildCreateReq()))
                    .isInstanceOf(ApiException.class)
                    .hasMessageContaining("already exists");
        }

        @Test @DisplayName("rejects when garage not found for owner")
        void rejectsNoGarage() {
            given(garageRepository.findByOwnerId(2L)).willReturn(Optional.empty());

            assertThatThrownBy(() -> svc.createQuotation(2L, buildCreateReq()))
                    .isInstanceOf(ApiException.class)
                    .hasMessageContaining("Garage not found");
        }

        @Test @DisplayName("uses default validUntil +24h when not provided")
        void defaultValidUntil() {
            given(garageRepository.findByOwnerId(2L)).willReturn(Optional.of(garage));
            given(requestRepository.findByIdAndGarageId(100L, 20L))
                    .willReturn(Optional.of(inspectionRequest));
            given(quotationRepository.existsByRequestIdAndGarageId(100L, 20L))
                    .willReturn(false);
            given(quotationRepository.save(any())).willAnswer(inv -> {
                Quotation q = inv.getArgument(0);
                q.setId(503L);
                assertThat(q.getValidUntil()).isAfter(LocalDateTime.now().plusHours(23));
                return q;
            });

            svc.createQuotation(2L, buildCreateReq());
            verify(quotationRepository).save(any());
        }

        @Test @DisplayName("tax and discount default to zero when null")
        void taxDiscountDefaultZero() {
            CreateQuotationRequest req = new CreateQuotationRequest(
                    "100",
                    "Engine inspection done — full details here",
                    new BigDecimal("1000.00"),
                    new BigDecimal("99.00"),
                    null, null, null,
                    "2 hours", null, null
            );
            given(garageRepository.findByOwnerId(2L)).willReturn(Optional.of(garage));
            given(requestRepository.findByIdAndGarageId(100L, 20L))
                    .willReturn(Optional.of(inspectionRequest));
            given(quotationRepository.existsByRequestIdAndGarageId(100L, 20L))
                    .willReturn(false);
            given(quotationRepository.save(any())).willAnswer(inv -> {
                Quotation q = inv.getArgument(0);
                q.setId(504L);
                // labour(1000) + visiting(99) + parts(0) + tax(0) - discount(0) = 1099
                assertThat(q.getTotalAmount()).isEqualByComparingTo("1099.00");
                return q;
            });

            svc.createQuotation(2L, req);
            verify(quotationRepository).save(any());
        }
    }

    // ── sendQuotation ────────────────────────────────────────────────────────

    @Nested @DisplayName("sendQuotation")
    class SendQuotation {

        @Test @DisplayName("DRAFT → SENT, updates request status and notifies user")
        void sendsQuotationAndTransitionsRequest() {
            draftQuotation.setStatus(QuotationStatus.DRAFT);
            given(garageRepository.findByOwnerId(2L)).willReturn(Optional.of(garage));
            given(quotationRepository.findByIdAndGarageId(501L, 20L))
                    .willReturn(Optional.of(draftQuotation));
            given(quotationRepository.save(any())).willReturn(draftQuotation);
            given(requestRepository.findById(100L))
                    .willReturn(Optional.of(inspectionRequest));
            given(requestRepository.save(any())).willReturn(inspectionRequest);

            QuotationDto result = svc.sendQuotation(2L, 501L);

            assertThat(result.getStatus()).isEqualTo(QuotationStatus.SENT);
            verify(notificationService).createNotification(
                    eq(1L), eq(UserRole.USER), eq("QUOTATION_RECEIVED"),
                    any(), any(), any());
        }

        @Test @DisplayName("sets estimatedCost on request to quotation totalAmount")
        void setsEstimatedCostOnRequest() {
            draftQuotation.setStatus(QuotationStatus.DRAFT);
            draftQuotation.setTotalAmount(new BigDecimal("1299.00"));
            given(garageRepository.findByOwnerId(2L)).willReturn(Optional.of(garage));
            given(quotationRepository.findByIdAndGarageId(501L, 20L))
                    .willReturn(Optional.of(draftQuotation));
            given(quotationRepository.save(any())).willReturn(draftQuotation);
            given(requestRepository.findById(100L))
                    .willReturn(Optional.of(inspectionRequest));
            given(requestRepository.save(any())).willAnswer(inv -> {
                AssistanceRequest r = inv.getArgument(0);
                assertThat(r.getEstimatedCost()).isEqualByComparingTo("1299.00");
                return r;
            });

            svc.sendQuotation(2L, 501L);
            verify(requestRepository).save(any());
        }

        @Test @DisplayName("404 when quotation does not belong to garage")
        void quotationNotFoundForGarage() {
            given(garageRepository.findByOwnerId(2L)).willReturn(Optional.of(garage));
            given(quotationRepository.findByIdAndGarageId(999L, 20L))
                    .willReturn(Optional.empty());

            assertThatThrownBy(() -> svc.sendQuotation(2L, 999L))
                    .isInstanceOf(ApiException.class)
                    .hasMessageContaining("Quotation not found");
        }
    }

    // ── approveQuotation ─────────────────────────────────────────────────────

    @Nested @DisplayName("approveQuotation")
    class ApproveQuotation {

        @Test @DisplayName("SENT → APPROVED, sets approvedAt, advances request, notifies garage")
        void approvesAndTransitionsRequest() {
            given(quotationRepository.findByIdAndUserId(500L, 1L))
                    .willReturn(Optional.of(sentQuotation));
            given(quotationRepository.save(any())).willReturn(sentQuotation);
            given(requestRepository.findById(100L))
                    .willReturn(Optional.of(inspectionRequest));
            given(requestRepository.save(any())).willReturn(inspectionRequest);

            QuotationDto result = svc.approveQuotation(500L, 1L);

            assertThat(result.getStatus()).isEqualTo(QuotationStatus.APPROVED);
            assertThat(result.getApprovedAt()).isNotNull();
            verify(notificationService).createNotification(
                    eq(2L), eq(UserRole.GARAGE_OWNER), eq("QUOTATION_APPROVED"),
                    any(), any(), any());
        }

        @Test @DisplayName("sets finalCost on request to quotation totalAmount")
        void setsFinalCostOnRequest() {
            sentQuotation.setTotalAmount(new BigDecimal("1699.00"));
            given(quotationRepository.findByIdAndUserId(500L, 1L))
                    .willReturn(Optional.of(sentQuotation));
            given(quotationRepository.save(any())).willReturn(sentQuotation);
            given(requestRepository.findById(100L))
                    .willReturn(Optional.of(inspectionRequest));
            given(requestRepository.save(any())).willAnswer(inv -> {
                AssistanceRequest r = inv.getArgument(0);
                assertThat(r.getFinalCost()).isEqualByComparingTo("1699.00");
                return r;
            });

            svc.approveQuotation(500L, 1L);
            verify(requestRepository).save(any());
        }

        @Test @DisplayName("rejects approval when status is not SENT")
        void rejectsDraftApproval() {
            draftQuotation.setStatus(QuotationStatus.DRAFT);
            given(quotationRepository.findByIdAndUserId(501L, 1L))
                    .willReturn(Optional.of(draftQuotation));

            assertThatThrownBy(() -> svc.approveQuotation(501L, 1L))
                    .isInstanceOf(ApiException.class)
                    .hasMessageContaining("cannot be approved");
        }

        @Test @DisplayName("rejects approval of expired quotation")
        void rejectsExpiredQuotation() {
            sentQuotation.setValidUntil(LocalDateTime.now().minusHours(1));
            given(quotationRepository.findByIdAndUserId(500L, 1L))
                    .willReturn(Optional.of(sentQuotation));

            assertThatThrownBy(() -> svc.approveQuotation(500L, 1L))
                    .isInstanceOf(ApiException.class)
                    .hasMessageContaining("expired");
        }

        @Test @DisplayName("404 when quotation does not belong to user")
        void quotationNotFoundForUser() {
            given(quotationRepository.findByIdAndUserId(500L, 99L))
                    .willReturn(Optional.empty());

            assertThatThrownBy(() -> svc.approveQuotation(500L, 99L))
                    .isInstanceOf(ApiException.class)
                    .hasMessageContaining("Quotation not found");
        }
    }

    // ── rejectQuotation ───────────────────────────────────────────────────────

    @Nested @DisplayName("rejectQuotation")
    class RejectQuotation {

        @Test @DisplayName("SENT → REJECTED, sets rejectedAt and reason")
        void rejectsQuotationWithReason() {
            given(quotationRepository.findByIdAndUserId(500L, 1L))
                    .willReturn(Optional.of(sentQuotation));
            given(quotationRepository.save(any())).willReturn(sentQuotation);

            QuotationDto result = svc.rejectQuotation(500L, 1L,
                    new RejectQuotationRequest("Price is too high for the work described"));

            assertThat(result.getStatus()).isEqualTo(QuotationStatus.REJECTED);
            assertThat(result.getRejectedAt()).isNotNull();
            assertThat(result.getRejectionReason())
                    .isEqualTo("Price is too high for the work described");
        }

        @Test @DisplayName("rejects when status is not SENT (e.g. already APPROVED)")
        void rejectsAlreadyApproved() {
            sentQuotation.setStatus(QuotationStatus.APPROVED);
            given(quotationRepository.findByIdAndUserId(500L, 1L))
                    .willReturn(Optional.of(sentQuotation));

            assertThatThrownBy(() -> svc.rejectQuotation(500L, 1L,
                    new RejectQuotationRequest("Changed my mind after approval")))
                    .isInstanceOf(ApiException.class)
                    .hasMessageContaining("cannot be rejected");
        }

        @Test @DisplayName("404 when quotation not found for user")
        void notFoundForUser() {
            given(quotationRepository.findByIdAndUserId(500L, 99L))
                    .willReturn(Optional.empty());

            assertThatThrownBy(() -> svc.rejectQuotation(500L, 99L,
                    new RejectQuotationRequest("Not interested in this service anymore")))
                    .isInstanceOf(ApiException.class)
                    .hasMessageContaining("Quotation not found");
        }
    }

    // ── updateQuotation ───────────────────────────────────────────────────────

    @Nested @DisplayName("updateQuotation")
    class UpdateQuotation {

        @Test @DisplayName("updates DRAFT quotation fields and recalculates total")
        void updatesDraftQuotation() {
            given(garageRepository.findByOwnerId(2L)).willReturn(Optional.of(garage));
            given(quotationRepository.findByIdAndGarageId(501L, 20L))
                    .willReturn(Optional.of(draftQuotation));
            given(quotationRepository.save(any())).willAnswer(inv -> {
                Quotation q = inv.getArgument(0);
                q.setId(501L);
                return q;
            });

            CreateQuotationRequest req = new CreateQuotationRequest(
                    "100",
                    "Updated inspection — needs new brake pads too",
                    new BigDecimal("2000.00"),
                    new BigDecimal("99.00"),
                    List.of(new CreateQuotationRequest.PartEntry("Brake Pad", 4, new BigDecimal("150.00"))),
                    BigDecimal.ZERO,
                    new BigDecimal("50.00"),
                    "5 hours",
                    "Updated terms",
                    null
            );

            QuotationDto result = svc.updateQuotation(2L, 501L, req);

            // labour(2000) + visiting(99) + parts(4*150=600) + tax(0) - discount(50) = 2649
            assertThat(result.getTotalAmount()).isEqualByComparingTo("2649.00");
            assertThat(result.getInspectionNotes())
                    .isEqualTo("Updated inspection — needs new brake pads too");
        }

        @Test @DisplayName("rejects update on non-DRAFT quotation")
        void rejectsUpdateOnSent() {
            given(garageRepository.findByOwnerId(2L)).willReturn(Optional.of(garage));
            given(quotationRepository.findByIdAndGarageId(500L, 20L))
                    .willReturn(Optional.of(sentQuotation)); // SENT

            assertThatThrownBy(() -> svc.updateQuotation(2L, 500L, buildCreateReq()))
                    .isInstanceOf(ApiException.class)
                    .hasMessageContaining("Cannot update sent quotation");
        }

        @Test @DisplayName("404 when quotation not found for garage")
        void notFoundForGarage() {
            given(garageRepository.findByOwnerId(2L)).willReturn(Optional.of(garage));
            given(quotationRepository.findByIdAndGarageId(999L, 20L))
                    .willReturn(Optional.empty());

            assertThatThrownBy(() -> svc.updateQuotation(2L, 999L, buildCreateReq()))
                    .isInstanceOf(ApiException.class)
                    .hasMessageContaining("Quotation not found");
        }
    }

    // ── getQuotation ──────────────────────────────────────────────────────────

    @Nested @DisplayName("getQuotation")
    class GetQuotation {

        @Test @DisplayName("user can retrieve their own quotation")
        void userCanReadOwn() {
            given(quotationRepository.findById(500L))
                    .willReturn(Optional.of(sentQuotation));

            QuotationDto result = svc.getQuotation(500L, 1L, "USER");
            assertThat(result.get_id()).isEqualTo("500");
        }

        @Test @DisplayName("garage owner can retrieve quotation for their garage")
        void garageOwnerCanRead() {
            given(quotationRepository.findById(500L))
                    .willReturn(Optional.of(sentQuotation));
            given(garageRepository.findByOwnerId(2L)).willReturn(Optional.of(garage));

            QuotationDto result = svc.getQuotation(500L, 2L, "GARAGE_OWNER");
            assertThat(result.get_id()).isEqualTo("500");
        }

        @Test @DisplayName("admin can retrieve any quotation")
        void adminCanRead() {
            given(quotationRepository.findById(500L))
                    .willReturn(Optional.of(sentQuotation));

            QuotationDto result = svc.getQuotation(500L, 99L, "ADMIN");
            assertThat(result.get_id()).isEqualTo("500");
        }

        @Test @DisplayName("denies access to unrelated user")
        void deniesUnrelatedUser() {
            User stranger = User.builder().id(99L).build();
            Quotation q = Quotation.builder()
                    .id(500L).user(user).garage(garage).request(inspectionRequest)
                    .inspectionNotes("notes").labourCharge(BigDecimal.ONE)
                    .visitingCharge(BigDecimal.ONE).tax(BigDecimal.ZERO)
                    .discount(BigDecimal.ZERO).totalAmount(BigDecimal.TEN)
                    .estimatedRepairTime("1h")
                    .validUntil(LocalDateTime.now().plusHours(1))
                    .status(QuotationStatus.SENT).build();
            q.setParts(new ArrayList<>());

            given(quotationRepository.findById(500L)).willReturn(Optional.of(q));
            given(garageRepository.findByOwnerId(99L)).willReturn(Optional.empty());

            assertThatThrownBy(() -> svc.getQuotation(500L, 99L, "USER"))
                    .isInstanceOf(ApiException.class)
                    .hasMessageContaining("Access denied");
        }

        @Test @DisplayName("404 when quotation does not exist")
        void notFound() {
            given(quotationRepository.findById(999L)).willReturn(Optional.empty());

            assertThatThrownBy(() -> svc.getQuotation(999L, 1L, "USER"))
                    .isInstanceOf(ApiException.class)
                    .hasMessageContaining("Quotation not found");
        }
    }

    // ── getQuotationByRequest ─────────────────────────────────────────────────

    @Nested @DisplayName("getQuotationByRequest")
    class GetQuotationByRequest {

        @Test @DisplayName("user can retrieve quotation for their request")
        void userCanRetrieve() {
            given(quotationRepository.findFirstByRequestIdOrderByCreatedAtDesc(100L))
                    .willReturn(Optional.of(sentQuotation));

            QuotationDto result = svc.getQuotationByRequest(100L, 1L);
            assertThat(result.get_id()).isEqualTo("500");
        }

        @Test @DisplayName("garage owner can retrieve quotation for their request")
        void garageOwnerCanRetrieve() {
            given(quotationRepository.findFirstByRequestIdOrderByCreatedAtDesc(100L))
                    .willReturn(Optional.of(sentQuotation));
            given(garageRepository.findByOwnerId(2L)).willReturn(Optional.of(garage));

            QuotationDto result = svc.getQuotationByRequest(100L, 2L);
            assertThat(result.get_id()).isEqualTo("500");
        }

        @Test @DisplayName("denies unrelated user")
        void deniesUnrelated() {
            given(quotationRepository.findFirstByRequestIdOrderByCreatedAtDesc(100L))
                    .willReturn(Optional.of(sentQuotation));
            given(garageRepository.findByOwnerId(99L)).willReturn(Optional.empty());

            assertThatThrownBy(() -> svc.getQuotationByRequest(100L, 99L))
                    .isInstanceOf(ApiException.class)
                    .hasMessageContaining("Access denied");
        }

        @Test @DisplayName("404 when no quotation exists for request")
        void notFound() {
            given(quotationRepository.findFirstByRequestIdOrderByCreatedAtDesc(999L))
                    .willReturn(Optional.empty());

            assertThatThrownBy(() -> svc.getQuotationByRequest(999L, 1L))
                    .isInstanceOf(ApiException.class)
                    .hasMessageContaining("Quotation not found");
        }
    }
}
