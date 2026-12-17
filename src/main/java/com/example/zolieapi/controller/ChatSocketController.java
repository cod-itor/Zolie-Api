package com.example.zolieapi.controller;

import com.example.zolieapi.dto.request.DeliveredRequest;
import com.example.zolieapi.dto.request.ReadRequest;
import com.example.zolieapi.dto.request.SendMessageRequest;
import com.example.zolieapi.dto.request.TypingRequest;
import com.example.zolieapi.dto.response.MessageAckResponse;
import com.example.zolieapi.dto.response.MessageResponse;
import com.example.zolieapi.dto.response.TypingResponse;
import com.example.zolieapi.exception.ApiException;
import com.example.zolieapi.exception.ErrorCode;
import com.example.zolieapi.exception.ErrorResponse;
import com.example.zolieapi.security.RateLimiter;
import com.example.zolieapi.service.ConversationService;
import java.security.Principal;
import java.time.Duration;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.messaging.handler.annotation.DestinationVariable;
import org.springframework.messaging.handler.annotation.MessageExceptionHandler;
import org.springframework.messaging.handler.annotation.MessageMapping;
import org.springframework.messaging.handler.annotation.Payload;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.messaging.simp.annotation.SendToUser;
import org.springframework.stereotype.Controller;

@Controller
@RequiredArgsConstructor
public class ChatSocketController {

    private static final String ACKS_QUEUE = "/queue/acks";
    private static final String TYPING_QUEUE = "/queue/typing";

    private final ConversationService conversationService;
    private final SimpMessagingTemplate messagingTemplate;
    private final RateLimiter rateLimiter;

    @MessageMapping("/conversations/{id}/messages")
    public void send(@DestinationVariable UUID id, @Payload SendMessageRequest request, Principal principal) {
        MessageResponse message = conversationService.send(userId(principal), id, request);
        messagingTemplate.convertAndSendToUser(principal.getName(), ACKS_QUEUE,
                new MessageAckResponse(message.clientMessageId(), message.id(), message.createdAt()));
    }

    @MessageMapping("/conversations/{id}/typing")
    public void typing(@DestinationVariable UUID id, @Payload TypingRequest request, Principal principal) {
        UUID userId = userId(principal);
        if (!rateLimiter.tryAcquire("typing", userId + ":" + id, 1, Duration.ofSeconds(2))) {
            return;
        }
        TypingResponse response = new TypingResponse(id, userId, request.typing());
        conversationService.recipientsOf(userId, id).forEach(recipientId ->
                messagingTemplate.convertAndSendToUser(recipientId.toString(), TYPING_QUEUE, response));
    }

    @MessageMapping("/conversations/{id}/read")
    public void read(@DestinationVariable UUID id, @Payload ReadRequest request, Principal principal) {
        UUID userId = userId(principal);
        if (rateLimiter.tryAcquire("read", userId + ":" + id, 2, Duration.ofSeconds(1))) {
            conversationService.markRead(userId, id, request.lastReadMessageId());
        }
    }

    @MessageMapping("/conversations/{id}/delivered")
    public void delivered(@DestinationVariable UUID id, @Payload DeliveredRequest request, Principal principal) {
        UUID userId = userId(principal);
        if (rateLimiter.tryAcquire("delivered", userId + ":" + id, 4, Duration.ofSeconds(1))) {
            conversationService.markDelivered(userId, id, request == null ? null : request.lastMessageId());
        }
    }

    @MessageExceptionHandler(ApiException.class)
    @SendToUser("/queue/errors")
    public ErrorResponse handleError(ApiException e) {
        return ErrorResponse.of(e.getCode(), e.getMessage());
    }

    @MessageExceptionHandler(Exception.class)
    @SendToUser("/queue/errors")
    public ErrorResponse handleInvalidMessage(Exception e) {
        return ErrorResponse.of(ErrorCode.VALIDATION_FAILED, ErrorCode.VALIDATION_FAILED.getDefaultMessage());
    }

    private UUID userId(Principal principal) {
        return UUID.fromString(principal.getName());
    }
}
