package com.garagemate.api.domain.complaint;

import com.garagemate.api.domain.complaint.dto.ComplaintDto;
import com.garagemate.api.domain.complaint.dto.CreateComplaintRequest;
import com.garagemate.api.domain.garage.Garage;
import com.garagemate.api.domain.garage.VerificationStatus;
import com.garagemate.api.domain.request.AssistanceRequest;
import com.garagemate.api.domain.request.AssistanceRequestRepository;
import com.garagemate.api.domain.request.IssueCategory;
import com.garagemate.api.domain.request.RequestStatus;
import com.garagemate.api.domain.request.Urgency;
import com.garagemate.api.domain.user.User;
import com.garagemate.api.domain.user.UserRepository;
import com.garagemate.api.domain.user.UserRole;
import com.garagemate.api.exception.ApiException;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
@DisplayName("ComplaintService")
class ComplaintServiceTest {

    @Mock private ComplaintRepository         complaintRepository;
    @Mock private AssistanceRequestRepository requestRepository;
    @Mock private UserRepository              userRepository;

    @InjectMocks private ComplaintService svc;

    private User user;
    private Garage garage;
    private AssistanceRequest request;
    private Complaint openComplaint;

    @BeforeEach
    void setUp() {
        user = User.builder().id(1L).name("Alice")
                .email("alice@test.com").mobile("9876543210")
                .role(UserRole.USER).build();

        User garageOwner = User.builder().id(2L).name("Owner")
                .email("owner@test.com").role(UserRole.GARAGE_OWNER).build();

        garage = new Garage();
        garage.setId(20L);
        garage.setOwner(garageOwner);
        garage.setName("Quick Fix");
        garage.setPhone("9876543210");
        garage.setAddress("123 Main St");
        garage.setCity("Mumbai");
        garage.setState("Maharashtra");
        garage.setPincode("400001");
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

        request = new AssistanceRequest();
        request.setId(100L);
        request.setUser(user);
        request.setGarage(garage);
        request.setIssueCategory(IssueCategory.TYRE_PUNCTURE);
        request.setIssueDescription("Flat tyre");
        request.setLatitude(new BigDecimal("12.9716"));
        request.setLongitude(new BigDecimal("77.5946"));
        request.setAddress("Test Location");
        request.setStatus(RequestStatus.PAID);
        request.setUrgency(Urgency.MEDIUM);
        request.setBookingFee(new BigDecimal("99.00"));
        request.setIssueImages(new ArrayList<>());
        request.setStatusHistory(new ArrayList<>());

        openComplaint = Complaint.builder()
                .id(500L).user(user).request(request).garage(garage)
                .category("SERVICE_QUALITY")
                .description("The mechanic arrived late and did poor work")
                .status(ComplaintStatus.OPEN)
                .build();
    }

    // ── createComplaint ───────────────────────────────────────────────────────

    @Nested @DisplayName("createComplaint")
    class CreateComplaint {

        @Test @DisplayName("creates complaint with OPEN status, copies garageId from request")
        void createsWithOpenStatus() {
            given(requestRepository.findByIdAndUserId(100L, 1L))
                    .willReturn(Optional.of(request));
            given(userRepository.findById(1L)).willReturn(Optional.of(user));
            given(complaintRepository.save(any())).willAnswer(inv -> {
                Complaint c = inv.getArgument(0);
                c.setId(500L);
                return c;
            });

            ComplaintDto result = svc.createComplaint(1L,
                    new CreateComplaintRequest(100L, "SERVICE_QUALITY",
                            "The mechanic arrived late and did poor work"));

            assertThat(result.get_id()).isEqualTo("500");
            assertThat(result.getStatus()).isEqualTo(ComplaintStatus.OPEN);
            assertThat(result.getCategory()).isEqualTo("SERVICE_QUALITY");
            verify(complaintRepository).save(any(Complaint.class));
        }

        @Test @DisplayName("garageId is null when request has no garage (broadcast)")
        void nullGarageForBroadcastRequest() {
            request.setGarage(null);
            given(requestRepository.findByIdAndUserId(100L, 1L))
                    .willReturn(Optional.of(request));
            given(userRepository.findById(1L)).willReturn(Optional.of(user));
            given(complaintRepository.save(any())).willAnswer(inv -> {
                Complaint c = inv.getArgument(0);
                c.setId(501L);
                return c;
            });

            ComplaintDto result = svc.createComplaint(1L,
                    new CreateComplaintRequest(100L, "OTHER", "No garage issue"));

            assertThat(result.getGarageId()).isNull();
        }

        @Test @DisplayName("404 when request not found or not owned by user")
        void requestNotFound() {
            given(requestRepository.findByIdAndUserId(100L, 99L))
                    .willReturn(Optional.empty());

            assertThatThrownBy(() -> svc.createComplaint(99L,
                    new CreateComplaintRequest(100L, "SERVICE_QUALITY", "Bad service")))
                    .isInstanceOf(ApiException.class)
                    .hasMessageContaining("Request not found");
        }

        @Test @DisplayName("cross-user: cannot create complaint for another user's request")
        void crossUserPrevented() {
            // userId=2 tries to submit for a request owned by userId=1
            given(requestRepository.findByIdAndUserId(100L, 2L))
                    .willReturn(Optional.empty());

            assertThatThrownBy(() -> svc.createComplaint(2L,
                    new CreateComplaintRequest(100L, "OVERCHARGING", "Charged too much")))
                    .isInstanceOf(ApiException.class)
                    .hasMessageContaining("Request not found");
        }
    }

    // ── getMyComplaints ───────────────────────────────────────────────────────

    @Nested @DisplayName("getMyComplaints")
    class GetMyComplaints {

        @Test @DisplayName("returns user's complaints with request and garage refs populated")
        void returnsComplaints() {
            given(complaintRepository.findByUserIdOrderByCreatedAtDesc(1L))
                    .willReturn(List.of(openComplaint));

            List<ComplaintDto> results = svc.getMyComplaints(1L);

            assertThat(results).hasSize(1);
            assertThat(results.get(0).get_id()).isEqualTo("500");
            assertThat(results.get(0).getStatus()).isEqualTo(ComplaintStatus.OPEN);
            // requestId should be populated with issueCategory and address
            assertThat(results.get(0).getRequestId()).isNotNull();
            assertThat(results.get(0).getRequestId().getIssueCategory())
                    .isEqualTo("TYRE_PUNCTURE");
            // garageId should be populated with name
            assertThat(results.get(0).getGarageId()).isNotNull();
            assertThat(results.get(0).getGarageId().getName()).isEqualTo("Quick Fix");
        }

        @Test @DisplayName("returns empty list when user has no complaints")
        void emptyList() {
            given(complaintRepository.findByUserIdOrderByCreatedAtDesc(99L))
                    .willReturn(List.of());

            assertThat(svc.getMyComplaints(99L)).isEmpty();
        }
    }

    // ── getComplaint ──────────────────────────────────────────────────────────

    @Nested @DisplayName("getComplaint")
    class GetComplaint {

        @Test @DisplayName("owner can read own complaint with full population")
        void ownerCanRead() {
            given(complaintRepository.findById(500L))
                    .willReturn(Optional.of(openComplaint));

            ComplaintDto result = svc.getComplaint(500L, 1L, UserRole.USER);

            assertThat(result.get_id()).isEqualTo("500");
            // userId should be fully populated with name and email
            assertThat(result.getUserId()).isNotNull();
            assertThat(result.getUserId().getName()).isEqualTo("Alice");
            assertThat(result.getUserId().getEmail()).isEqualTo("alice@test.com");
        }

        @Test @DisplayName("ADMIN can read any complaint")
        void adminCanRead() {
            given(complaintRepository.findById(500L))
                    .willReturn(Optional.of(openComplaint));

            assertThatCode(() -> svc.getComplaint(500L, 99L, UserRole.ADMIN))
                    .doesNotThrowAnyException();
        }

        @Test @DisplayName("denies access to unrelated user")
        void deniesUnrelatedUser() {
            given(complaintRepository.findById(500L))
                    .willReturn(Optional.of(openComplaint));

            assertThatThrownBy(() -> svc.getComplaint(500L, 99L, UserRole.USER))
                    .isInstanceOf(ApiException.class)
                    .hasMessageContaining("Access denied");
        }

        @Test @DisplayName("GARAGE_OWNER cannot read complaint they are not party to")
        void garageOwnerDenied() {
            given(complaintRepository.findById(500L))
                    .willReturn(Optional.of(openComplaint));

            assertThatThrownBy(() -> svc.getComplaint(500L, 2L, UserRole.GARAGE_OWNER))
                    .isInstanceOf(ApiException.class)
                    .hasMessageContaining("Access denied");
        }

        @Test @DisplayName("404 when complaint not found")
        void notFound() {
            given(complaintRepository.findById(999L)).willReturn(Optional.empty());

            assertThatThrownBy(() -> svc.getComplaint(999L, 1L, UserRole.USER))
                    .isInstanceOf(ApiException.class)
                    .hasMessageContaining("Complaint not found");
        }

        @Test @DisplayName("resolvedBy is populated with name when present")
        void resolvedByPopulated() {
            User admin = User.builder().id(99L).name("Admin User")
                    .email("admin@test.com").role(UserRole.ADMIN).build();
            Complaint resolved = Complaint.builder()
                    .id(501L).user(user).request(request).garage(garage)
                    .category("SERVICE_QUALITY")
                    .description("Bad service experience")
                    .status(ComplaintStatus.RESOLVED)
                    .resolution("Refund issued")
                    .resolvedBy(admin)
                    .build();
            given(complaintRepository.findById(501L)).willReturn(Optional.of(resolved));

            ComplaintDto result = svc.getComplaint(501L, 1L, UserRole.USER);

            assertThat(result.getResolvedBy()).isNotNull();
            assertThat(result.getResolvedBy().getName()).isEqualTo("Admin User");
            assertThat(result.getResolution()).isEqualTo("Refund issued");
        }
    }
}
