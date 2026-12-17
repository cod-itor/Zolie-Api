package com.example.zolieapi.controller;

import com.example.zolieapi.common.CursorPage;
import com.example.zolieapi.dto.request.OpenConversationRequest;
import com.example.zolieapi.dto.request.ReadRequest;
import com.example.zolieapi.dto.request.SendMessageRequest;
import com.example.zolieapi.dto.response.ConversationResponse;
import com.example.zolieapi.dto.response.CountResponse;
import com.example.zolieapi.dto.response.MessageResponse;
import com.example.zolieapi.dto.response.ReadReceiptResponse;
import com.example.zolieapi.security.CurrentUser;
import com.example.zolieapi.service.ConversationService;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/conversations")
@RequiredArgsConstructor
public class ConversationController {

    private final ConversationService conversationService;
    private final CurrentUser currentUser;

    @GetMapping
    public CursorPage<ConversationResponse> list(
            @Parameter(schema = @Schema(allowableValues = {"inbox", "unread", "requests", "dating"}))
            @RequestParam(defaultValue = "inbox") String folder,
            @RequestParam(required = false) String q,
            @RequestParam(required = false) String cursor,
            @RequestParam(required = false) Integer limit) {
        return conversationService.list(currentUser.id(), folder, q, cursor, limit);
    }

    @PostMapping
    public ConversationResponse open(@Valid @RequestBody OpenConversationRequest request) {
        return conversationService.open(currentUser.id(), request.userId());
    }

    @GetMapping("/unread-count")
    public CountResponse unreadCount() {
        return conversationService.countUnreadConversations(currentUser.id());
    }

    @GetMapping("/{id}/messages/search")
    public CursorPage<MessageResponse> searchMessages(@PathVariable UUID id, @RequestParam String q,
                                                      @RequestParam(required = false) String cursor,
                                                      @RequestParam(required = false) Integer limit) {
        return conversationService.search(currentUser.id(), id, q, cursor, limit);
    }

    @PutMapping("/{id}/pin")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void pin(@PathVariable UUID id) {
        conversationService.setPinned(currentUser.id(), id, true);
    }

    @DeleteMapping("/{id}/pin")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void unpin(@PathVariable UUID id) {
        conversationService.setPinned(currentUser.id(), id, false);
    }

    @GetMapping("/{id}")
    public ConversationResponse get(@PathVariable UUID id) {
        return conversationService.get(currentUser.id(), id);
    }

    @GetMapping("/{id}/messages")
    public CursorPage<MessageResponse> listMessages(@PathVariable UUID id,
                                                    @RequestParam(required = false) String before,
                                                    @RequestParam(required = false) String cursor,
                                                    @RequestParam(required = false) Integer limit) {
        return conversationService.listMessages(currentUser.id(), id, before != null ? before : cursor, limit);
    }

    @PostMapping("/{id}/messages")
    @ResponseStatus(HttpStatus.CREATED)
    public MessageResponse send(@PathVariable UUID id, @Valid @RequestBody SendMessageRequest request) {
        return conversationService.send(currentUser.id(), id, request);
    }

    @PostMapping("/{id}/read")
    public ReadReceiptResponse markRead(@PathVariable UUID id, @RequestBody(required = false) ReadRequest request) {
        UUID lastReadMessageId = request == null ? null : request.lastReadMessageId();
        return conversationService.markRead(currentUser.id(), id, lastReadMessageId);
    }

    @PostMapping("/{id}/accept")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void accept(@PathVariable UUID id) {
        conversationService.accept(currentUser.id(), id);
    }

    @PutMapping("/{id}/mute")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void mute(@PathVariable UUID id) {
        conversationService.setMuted(currentUser.id(), id, true);
    }

    @DeleteMapping("/{id}/mute")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void unmute(@PathVariable UUID id) {
        conversationService.setMuted(currentUser.id(), id, false);
    }

    @GetMapping("/{id}/media")
    public CursorPage<MessageResponse> listMedia(@PathVariable UUID id,
                                                 @RequestParam(required = false) String cursor,
                                                 @RequestParam(required = false) Integer limit) {
        return conversationService.listMedia(currentUser.id(), id, cursor, limit);
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void clear(@PathVariable UUID id) {
        conversationService.clear(currentUser.id(), id);
    }
}
