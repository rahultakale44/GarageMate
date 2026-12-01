package com.garagemate.api.domain.offer;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.garagemate.api.config.TestSecurityConfig;
import com.garagemate.api.domain.offer.dto.*;
import com.garagemate.api.domain.request.RequestStatus;
import com.garagemate.api.domain.request.dto.RequestDto;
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
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;
import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@WebMvcTest(
    controllers = OfferController.class,
    excludeFilters = @ComponentScan.Filter(
        type = FilterType.ASSIGNABLE_TYPE,
        classes = JwtAuthenticationFilter.class
    )
)
@Import(TestSecurityConfig.class)
@DisplayName("OfferController (web layer)")
class OfferControllerTest {

    @Autowired MockMvc mockMvc;
    @Autowired ObjectMapper objectMapper;
    @MockBean  OfferService offerService;

    private OfferDto sampleOffer;

    @BeforeEach
    void setUp() {
        sampleOffer = OfferDto.builder()
                ._id("300")
                .requestId("100")
                .estimatedArrivalMinutes(15)
                .visitFee(new BigDecimal("200.00"))
                .status(OfferStatus.PENDING)
                .garageId(OfferDto.GarageRef.builder()
                        ._id("20").name("Test Garage").phone("9876543210")
                        .rating(BigDecimal.ZERO).reviewCount(0)
                        .build())
                .build();
    }

    // ── POST /api/offers/request/{requestId} ──────────────────────────────────

    @Test @DisplayName("POST /api/offers/request/100 → 201 for GARAGE_OWNER")
    void submitOffer() throws Exception {
        setOwnerPrincipal();
        given(offerService.submitOffer(eq(100L), eq(2L), any(CreateOfferRequest.class)))
                .willReturn(sampleOffer);

        mockMvc.perform(post("/api/offers/request/100")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"estimatedArrivalMinutes\":15," +
                                  "\"visitFee\":200,\"message\":\"Help\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data._id").value("300"))
                .andExpect(jsonPath("$.data.garageId._id").value("20"))
                .andExpect(jsonPath("$.data.status").value("PENDING"));
    }

    @Test @DisplayName("POST /api/offers/request/100 → 403 for USER")
    void submitOfferWrongRole() throws Exception {
        setUserPrincipal();
        mockMvc.perform(post("/api/offers/request/100")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"estimatedArrivalMinutes\":15,\"visitFee\":200}"))
                .andExpect(status().isForbidden());
    }

    @Test @DisplayName("POST /api/offers/request/100 → 422 when ETA below 5")
    void submitOfferInvalidEta() throws Exception {
        setOwnerPrincipal();
        mockMvc.perform(post("/api/offers/request/100")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"estimatedArrivalMinutes\":3,\"visitFee\":200}"))
                .andExpect(status().isUnprocessableEntity());
    }

    @Test @DisplayName("POST /api/offers/request/100 → 422 when visitFee negative")
    void submitOfferNegativeFee() throws Exception {
        setOwnerPrincipal();
        mockMvc.perform(post("/api/offers/request/100")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"estimatedArrivalMinutes\":15,\"visitFee\":-5}"))
                .andExpect(status().isUnprocessableEntity());
    }

    // ── GET /api/offers/request/{requestId} ────────────────────────────────────

    @Test @DisplayName("GET /api/offers/request/100 → 200 for USER")
    void getOffersForRequest() throws Exception {
        setUserPrincipal();
        given(offerService.getOffersForRequest(100L, 1L, "USER"))
                .willReturn(List.of(sampleOffer));

        mockMvc.perform(get("/api/offers/request/100"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0]._id").value("300"))
                .andExpect(jsonPath("$.data[0].garageId.name").value("Test Garage"));
    }

    @Test @DisplayName("GET /api/offers/request/100 → 403 for GARAGE_OWNER")
    void getOffersWrongRole() throws Exception {
        setOwnerPrincipal();
        mockMvc.perform(get("/api/offers/request/100"))
                .andExpect(status().isForbidden());
    }

    // ── POST /api/offers/{offerId}/accept ──────────────────────────────────────

    @Test @DisplayName("POST /api/offers/300/accept → 200 with { offer, request }")
    void acceptOffer() throws Exception {
        setUserPrincipal();
        AcceptOfferResponse resp = AcceptOfferResponse.builder()
                .offer(sampleOffer)
                .request(RequestDto.builder()._id("100")
                        .status(RequestStatus.GARAGE_SELECTED).build())
                .build();
        given(offerService.acceptOffer(300L, 1L)).willReturn(resp);

        mockMvc.perform(post("/api/offers/300/accept"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.offer._id").value("300"))
                .andExpect(jsonPath("$.data.offer.status").value("PENDING"))
                .andExpect(jsonPath("$.data.request._id").value("100"))
                .andExpect(jsonPath("$.data.request.status").value("GARAGE_SELECTED"));
    }

    @Test @DisplayName("POST /api/offers/300/accept → 403 for GARAGE_OWNER")
    void acceptOfferWrongRole() throws Exception {
        setOwnerPrincipal();
        mockMvc.perform(post("/api/offers/300/accept"))
                .andExpect(status().isForbidden());
    }

    // ── GET /api/offers/my-offers ─────────────────────────────────────────────

    @Test @DisplayName("GET /api/offers/my-offers → 200 for GARAGE_OWNER")
    void getMyOffers() throws Exception {
        setOwnerPrincipal();
        OfferDto withRequest = sampleOffer.toBuilder()
                .request(RequestDto.builder()._id("100")
                        .status(RequestStatus.OFFERS_RECEIVED).build())
                .build();
        given(offerService.getMyOffers(2L, null)).willReturn(List.of(withRequest));

        mockMvc.perform(get("/api/offers/my-offers"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0]._id").value("300"))
                .andExpect(jsonPath("$.data[0].request._id").value("100"));
    }

    @Test @DisplayName("GET /api/offers/my-offers → 403 for USER")
    void getMyOffersWrongRole() throws Exception {
        setUserPrincipal();
        mockMvc.perform(get("/api/offers/my-offers"))
                .andExpect(status().isForbidden());
    }

    // ── POST /api/offers/{offerId}/withdraw ──────────────────────────────────

    @Test @DisplayName("POST /api/offers/300/withdraw → 200 for GARAGE_OWNER")
    void withdrawOffer() throws Exception {
        setOwnerPrincipal();
        given(offerService.withdrawOffer(300L, 2L))
                .willReturn(sampleOffer.toBuilder().status(OfferStatus.WITHDRAWN).build());

        mockMvc.perform(post("/api/offers/300/withdraw"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.message").value("Offer withdrawn successfully"))
                .andExpect(jsonPath("$.data.status").value("WITHDRAWN"));
    }

    // ── Helpers ───────────────────────────────────────────────────────────────

    private void setUserPrincipal() {
        UserPrincipal p = UserPrincipal.builder()
                .userId(1L).email("alice@test.com").role(UserRole.USER).build();
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(p, null,
                        List.of(new SimpleGrantedAuthority("ROLE_USER"))));
    }

    private void setOwnerPrincipal() {
        UserPrincipal p = UserPrincipal.builder()
                .userId(2L).email("owner@test.com").role(UserRole.GARAGE_OWNER).build();
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(p, null,
                        List.of(new SimpleGrantedAuthority("ROLE_GARAGE_OWNER"))));
    }
}
