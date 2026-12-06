package com.garagemate.api.websocket;

import com.garagemate.api.domain.message.Message;
import com.garagemate.api.domain.message.MessageRepository;
import com.garagemate.api.domain.request.AssistanceRequest;
import com.garagemate.api.domain.request.AssistanceRequestRepository;
import com.garagemate.api.domain.user.User;
import com.garagemate.api.domain.user.UserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.messaging.handler.annotation.DestinationVariable;
import org.springframework.messaging.handler.annotation.MessageMapping;
import org.springframework.stereotype.Controller;

import java.util.Map;

/**
 * In-request chat — mirrors the MERN 'message:send' Socket.IO handler.
 *
 * Client sends to:  /app/request/{requestId}/message  body {message}
 * Subscribers of /topic/request/{requestId} receive
 *   {event: "message:new", data: {requestId, senderId, senderRole, message, timestamp}}
 *
 * Persistence: each chat message is stored in the Message table so history
 * survives reconnects (REST history endpoint can be added in Phase 6 if
 * the frontend requires it — the MERN one did not expose one).
 *
 * Authorization: the subscription guard already restricts who can SUBSCRIBE
 * to the request topic; the sender here must additionally be the request's
 * user or the assigned garage's owner (same party check).
 */
@Slf4j
@Controller
@RequiredArgsConstructor
public class ChatController {

    private final MessageRepository messageRepository;
    private final AssistanceRequestRepository requestRepository;
    private final UserRepository userRepository;
    private final RealTimeEventService realTimeEventService;

    @MessageMapping("/request/{requestId}/message")
    public void sendMessage(@DestinationVariable Long requestId,
                            java.util.Map<String, String> payload,
                            java.security.Principal principal) {
        StompPrincipal sender = (principal instanceof StompPrincipal sp) ? sp : null;
        if (sender == null) {
            throw new org.springframework.messaging.MessagingException("Authentication required");
        }

        String content = payload != null ? payload.get("message") : null;
        if (content == null || content.isBlank()) {
            throw new org.springframework.messaging.MessagingException("Message cannot be empty");
        }

        AssistanceRequest request = requestRepository.findById(requestId).orElse(null);
        if (request == null) {
            throw new org.springframework.messaging.MessagingException("Request not found");
        }

        // Sender must be a party to this request
        Long uid = sender.getUserId();
        boolean isRequestUser = request.getUser() != null
                && request.getUser().getId().equals(uid);
        boolean isGarageOwner = request.getGarage() != null
                && request.getGarage().getOwner() != null
                && request.getGarage().getOwner().getId().equals(uid);
        boolean isAdmin = sender.getRole() == com.garagemate.api.domain.user.UserRole.ADMIN;

        if (!isRequestUser && !isGarageOwner && !isAdmin) {
            throw new org.springframework.messaging.MessagingException("Access denied");
        }

        User user = userRepository.findById(uid).orElse(null);
        if (user == null) {
            throw new org.springframework.messaging.MessagingException("Sender not found");
        }

        // Persist
        Message msg = Message.builder()
                .request(request)
                .sender(user)
                .content(content)
                .isRead(false)
                .build();
        messageRepository.save(msg);

        // Broadcast — mirrors the MERN message:new payload exactly
        realTimeEventService.emitToRequest(requestId, "message:new", Map.of(
                "requestId", requestId,
                "senderId", uid,
                "senderRole", sender.getRole().name(),
                "message", content
        ));
    }
}
