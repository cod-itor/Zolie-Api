package com.example.zolieapi.controller;

import com.example.zolieapi.common.CursorPage;
import com.example.zolieapi.dto.request.CreateStoryRequest;
import com.example.zolieapi.dto.request.ReactionRequest;
import com.example.zolieapi.dto.request.StickerAnswerRequest;
import com.example.zolieapi.dto.request.StickerVoteRequest;
import com.example.zolieapi.dto.request.StoryReplyRequest;
import com.example.zolieapi.dto.response.MessageResponse;
import com.example.zolieapi.dto.response.StickerAnswersResponse;
import com.example.zolieapi.dto.response.StickerResponse;
import com.example.zolieapi.dto.response.StoryResponse;
import com.example.zolieapi.dto.response.StoryRingResponse;
import com.example.zolieapi.dto.response.UserSummaryResponse;
import com.example.zolieapi.security.CurrentUser;
import com.example.zolieapi.service.StoryService;
import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequiredArgsConstructor
public class StoryController {

    private final StoryService storyService;
    private final CurrentUser currentUser;

    @GetMapping("/stories/feed")
    public List<StoryRingResponse> feed() {
        return storyService.feed(currentUser.id());
    }

    @GetMapping("/users/{id}/stories")
    public List<StoryResponse> listByAuthor(@PathVariable UUID id) {
        return storyService.listByAuthor(currentUser.id(), id);
    }

    @PostMapping("/stories")
    @ResponseStatus(HttpStatus.CREATED)
    public StoryResponse create(@RequestHeader(value = "Idempotency-Key", required = false) UUID idempotencyKey,
                                @Valid @RequestBody CreateStoryRequest request) {
        return storyService.create(currentUser.id(), idempotencyKey, request);
    }

    @GetMapping("/stories/{id}")
    public StoryResponse get(@PathVariable UUID id) {
        return storyService.get(currentUser.id(), id);
    }

    @DeleteMapping("/stories/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable UUID id) {
        storyService.delete(currentUser.id(), id);
    }

    @PostMapping("/stories/{id}/views")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void markSeen(@PathVariable UUID id) {
        storyService.markSeen(currentUser.id(), id);
    }

    @GetMapping("/stories/{id}/viewers")
    public CursorPage<UserSummaryResponse> listViewers(@PathVariable UUID id,
                                                       @RequestParam(required = false) String cursor,
                                                       @RequestParam(required = false) Integer limit) {
        return storyService.listViewers(currentUser.id(), id, cursor, limit);
    }

    @PostMapping("/stories/{id}/replies")
    @ResponseStatus(HttpStatus.CREATED)
    public MessageResponse reply(@PathVariable UUID id, @Valid @RequestBody StoryReplyRequest request) {
        return storyService.reply(currentUser.id(), id, request.text());
    }

    @PostMapping("/stories/{id}/reactions")
    @ResponseStatus(HttpStatus.CREATED)
    public MessageResponse react(@PathVariable UUID id, @RequestBody ReactionRequest request) {
        return storyService.react(currentUser.id(), id, request.reaction());
    }

    @DeleteMapping("/stories/{id}/reactions")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void removeReaction(@PathVariable UUID id) {
        storyService.removeReaction(currentUser.id(), id);
    }

    @GetMapping("/me/stories/archive")
    public CursorPage<StoryResponse> listArchive(@RequestParam(required = false) String cursor,
                                                 @RequestParam(required = false) Integer limit) {
        return storyService.listArchive(currentUser.id(), cursor, limit);
    }

    @PostMapping("/stories/{id}/stickers/{stickerId}/votes")
    public StickerResponse vote(@PathVariable UUID id, @PathVariable UUID stickerId,
                                @Valid @RequestBody StickerVoteRequest request) {
        return storyService.vote(currentUser.id(), id, stickerId, request.option());
    }

    @PostMapping("/stories/{id}/stickers/{stickerId}/responses")
    @ResponseStatus(HttpStatus.CREATED)
    public MessageResponse answerSticker(@PathVariable UUID id, @PathVariable UUID stickerId,
                                         @Valid @RequestBody StickerAnswerRequest request) {
        return storyService.answerSticker(currentUser.id(), id, stickerId, request);
    }

    @GetMapping("/stories/{id}/stickers/{stickerId}/responses")
    public StickerAnswersResponse listStickerAnswers(@PathVariable UUID id, @PathVariable UUID stickerId,
                                                     @RequestParam(required = false) String cursor,
                                                     @RequestParam(required = false) Integer limit) {
        return storyService.listStickerAnswers(currentUser.id(), id, stickerId, cursor, limit);
    }

    @PutMapping("/stories/{id}/stickers/{stickerId}/reminder")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void setReminder(@PathVariable UUID id, @PathVariable UUID stickerId) {
        storyService.setReminder(currentUser.id(), id, stickerId, true);
    }

    @DeleteMapping("/stories/{id}/stickers/{stickerId}/reminder")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void removeReminder(@PathVariable UUID id, @PathVariable UUID stickerId) {
        storyService.setReminder(currentUser.id(), id, stickerId, false);
    }
}
