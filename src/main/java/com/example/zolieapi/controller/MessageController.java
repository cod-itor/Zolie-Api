package com.example.zolieapi.controller;

import com.example.zolieapi.common.CursorPage;
import com.example.zolieapi.dto.request.EditMessageRequest;
import com.example.zolieapi.dto.request.ForwardMessageRequest;
import com.example.zolieapi.dto.request.ReactionRequest;
import com.example.zolieapi.dto.response.MessageResponse;
import com.example.zolieapi.security.CurrentUser;
import com.example.zolieapi.service.ConversationService;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/messages")
@RequiredArgsConstructor
public class MessageController {

    private final ConversationService conversationService;
    private final CurrentUser currentUser;

    @GetMapping("/search")
    public CursorPage<MessageResponse> search(@RequestParam String q,
                                              @RequestParam(required = false) String cursor,
                                              @RequestParam(required = false) Integer limit) {
        return conversationService.search(currentUser.id(), null, q, cursor, limit);
    }

    @PatchMapping("/{id}")
    public MessageResponse edit(@PathVariable UUID id, @Valid @RequestBody EditMessageRequest request) {
        return conversationService.edit(currentUser.id(), id, request.text());
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable UUID id,
                       @Parameter(schema = @Schema(allowableValues = {"me", "everyone"}))
                       @RequestParam(name = "for", defaultValue = "me") String scope) {
        conversationService.deleteMessage(currentUser.id(), id, scope);
    }

    @PostMapping("/{id}/forward")
    @ResponseStatus(HttpStatus.CREATED)
    public List<MessageResponse> forward(@PathVariable UUID id, @Valid @RequestBody ForwardMessageRequest request) {
        return conversationService.forward(currentUser.id(), id, request.conversationIds());
    }

    @PutMapping("/{id}/reaction")
    public MessageResponse react(@PathVariable UUID id, @Valid @RequestBody ReactionRequest request) {
        return conversationService.react(currentUser.id(), id, request.reaction());
    }

    @DeleteMapping("/{id}/reaction")
    public MessageResponse removeReaction(@PathVariable UUID id) {
        return conversationService.removeReaction(currentUser.id(), id);
    }
}
