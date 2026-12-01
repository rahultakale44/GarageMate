package com.garagemate.api.domain.offer;

import com.garagemate.api.domain.request.AssistanceRequest;
import com.garagemate.api.domain.request.AssistanceRequestRepository;
import com.garagemate.api.domain.request.RequestStatus;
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
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
@DisplayName("OfferExpiryService")
class OfferExpiryServiceTest {

    @Mock private GarageOfferRepository       offerRepository;
    @Mock private AssistanceRequestRepository requestRepository;

    @InjectMocks private OfferExpiryService svc;

    private AssistanceRequest broadcastRequest;

    @BeforeEach
    void setUp() {
        broadcastRequest = new AssistanceRequest();
        broadcastRequest.setId(100L);
        broadcastRequest.setStatus(RequestStatus.OFFERS_RECEIVED);
        broadcastRequest.setBookingFee(new BigDecimal("99.00"));
        broadcastRequest.setIssueImages(new ArrayList<>());
        broadcastRequest.setStatusHistory(new ArrayList<>());
    }

    private GarageOffer staleOffer(Long id, Long requestId) {
        GarageOffer o = new GarageOffer();
        o.setId(id);
        AssistanceRequest req = new AssistanceRequest();
        req.setId(requestId);
        o.setRequest(req);
        o.setStatus(OfferStatus.PENDING);
        o.setExpiresAt(LocalDateTime.now().minusHours(1));
        return o;
    }

    @Test
    @DisplayName("no stale offers → returns 0, no request changes")
    void noStaleOffers() {
        given(offerRepository.findByStatusAndExpiresAtLessThanEqual(
                any(), any())).willReturn(List.of());

        int count = svc.expireOldOffers();

        assertThat(count).isZero();
        verify(requestRepository, org.mockito.Mockito.never()).save(any());
    }

    @Test
    @DisplayName("stale offers expired; request with no active offers → EXPIRED")
    void staleOffersCascadeRequestExpiry() {
        GarageOffer stale = staleOffer(300L, 100L);
        given(offerRepository.findByStatusAndExpiresAtLessThanEqual(
                org.mockito.ArgumentMatchers.eq(OfferStatus.PENDING), any()))
                .willReturn(List.of(stale));
        given(offerRepository.expireOffers(any())).willReturn(1);
        // No request has active offers
        given(offerRepository.findRequestIdsWithActiveOffers(List.of(100L)))
                .willReturn(List.of());
        given(requestRepository.findById(100L)).willReturn(Optional.of(broadcastRequest));
        given(requestRepository.save(any())).willAnswer(inv -> inv.getArgument(0));

        int count = svc.expireOldOffers();

        assertThat(count).isEqualTo(1);
        assertThat(broadcastRequest.getStatus()).isEqualTo(RequestStatus.EXPIRED);
        assertThat(broadcastRequest.getStatusHistory())
                .anyMatch(h -> "All offers expired without acceptance".equals(h.getNotes()));
    }

    @Test
    @DisplayName("request still has an active offer → NOT expired")
    void requestWithActiveOfferNotExpired() {
        GarageOffer stale = staleOffer(300L, 100L);
        given(offerRepository.findByStatusAndExpiresAtLessThanEqual(
                org.mockito.ArgumentMatchers.eq(OfferStatus.PENDING), any()))
                .willReturn(List.of(stale));
        given(offerRepository.expireOffers(any())).willReturn(1);
        // Request 100 still has a PENDING/ACCEPTED offer → skip cascade
        given(offerRepository.findRequestIdsWithActiveOffers(List.of(100L)))
                .willReturn(List.of(100L));
        // findById not needed — cascade skipped because requestId is in stillActive

        svc.expireOldOffers();

        assertThat(broadcastRequest.getStatus())
                .isEqualTo(RequestStatus.OFFERS_RECEIVED); // unchanged
    }

    @Test
    @DisplayName("request already past offer stage → not expired by cascade")
    void requestPastOfferStageNotTouched() {
        broadcastRequest.setStatus(RequestStatus.GARAGE_ACCEPTED);
        GarageOffer stale = staleOffer(300L, 100L);
        given(offerRepository.findByStatusAndExpiresAtLessThanEqual(
                org.mockito.ArgumentMatchers.eq(OfferStatus.PENDING), any()))
                .willReturn(List.of(stale));
        given(offerRepository.expireOffers(any())).willReturn(1);
        given(offerRepository.findRequestIdsWithActiveOffers(List.of(100L)))
                .willReturn(List.of());
        given(requestRepository.findById(100L)).willReturn(Optional.of(broadcastRequest));

        svc.expireOldOffers();

        assertThat(broadcastRequest.getStatus())
                .isEqualTo(RequestStatus.GARAGE_ACCEPTED); // unchanged
    }
}
