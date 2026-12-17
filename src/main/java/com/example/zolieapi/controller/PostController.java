package com.example.zolieapi.controller;

import com.example.zolieapi.common.CursorPage;
import com.example.zolieapi.dto.request.CreatePostRequest;
import com.example.zolieapi.dto.request.PollVoteRequest;
import com.example.zolieapi.dto.request.ReactionRequest;
import com.example.zolieapi.dto.request.UpdatePostRequest;
import com.example.zolieapi.dto.response.LikeResponse;
import com.example.zolieapi.dto.response.PollResponse;
import com.example.zolieapi.dto.response.PostResponse;
import com.example.zolieapi.dto.response.ReactionsResponse;
import com.example.zolieapi.dto.response.SaveResponse;
import com.example.zolieapi.dto.response.ShareResponse;
import com.example.zolieapi.dto.response.UserSummaryResponse;
import com.example.zolieapi.security.CurrentUser;
import com.example.zolieapi.service.PostService;
import io.swagger.v3.oas.annotations.security.SecurityRequirements;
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
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequiredArgsConstructor
public class PostController {

    private final PostService postService;
    private final CurrentUser currentUser;

    @PostMapping("/posts")
    @ResponseStatus(HttpStatus.CREATED)
    public PostResponse create(@RequestHeader(value = "Idempotency-Key", required = false) UUID idempotencyKey,
                               @Valid @RequestBody CreatePostRequest request) {
        return postService.create(currentUser.id(), idempotencyKey, request);
    }

    @GetMapping("/posts/{id}")
    @SecurityRequirements
    public PostResponse get(@PathVariable UUID id) {
        return postService.get(currentUser.idOrGuest(), id);
    }

    @PatchMapping("/posts/{id}")
    public PostResponse update(@PathVariable UUID id, @Valid @RequestBody UpdatePostRequest request) {
        return postService.update(currentUser.id(), id, request);
    }

    @DeleteMapping("/posts/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable UUID id) {
        postService.delete(currentUser.id(), id);
    }

    @GetMapping("/users/{id}/posts")
    @SecurityRequirements
    public CursorPage<PostResponse> listByAuthor(@PathVariable UUID id,
                                                 @RequestParam(required = false) String cursor,
                                                 @RequestParam(required = false) Integer limit) {
        return postService.listByAuthor(currentUser.idOrGuest(), id, cursor, limit);
    }

    @PutMapping("/posts/{id}/like")
    public LikeResponse like(@PathVariable UUID id, @RequestBody(required = false) ReactionRequest request) {
        return postService.like(currentUser.id(), id, request == null ? null : request.reaction());
    }

    @DeleteMapping("/posts/{id}/like")
    public LikeResponse unlike(@PathVariable UUID id) {
        return postService.unlike(currentUser.id(), id);
    }

    @GetMapping("/posts/{id}/likes")
    public CursorPage<UserSummaryResponse> listLikers(@PathVariable UUID id,
                                                      @RequestParam(required = false) String cursor,
                                                      @RequestParam(required = false) Integer limit) {
        return postService.listLikers(currentUser.id(), id, cursor, limit);
    }

    @GetMapping("/posts/{id}/reactions")
    public ReactionsResponse listReactions(@PathVariable UUID id,
                                           @RequestParam(required = false) String reaction,
                                           @RequestParam(required = false) String cursor,
                                           @RequestParam(required = false) Integer limit) {
        return postService.listReactions(currentUser.id(), id, reaction, cursor, limit);
    }

    @PutMapping("/posts/{id}/save")
    public SaveResponse save(@PathVariable UUID id) {
        return postService.save(currentUser.id(), id);
    }

    @DeleteMapping("/posts/{id}/save")
    public SaveResponse unsave(@PathVariable UUID id) {
        return postService.unsave(currentUser.id(), id);
    }

    @PutMapping("/posts/{id}/hide")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void hide(@PathVariable UUID id) {
        postService.hide(currentUser.id(), id);
    }

    @DeleteMapping("/posts/{id}/hide")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void unhide(@PathVariable UUID id) {
        postService.unhide(currentUser.id(), id);
    }

    @GetMapping("/users/{id}/posts/pinned")
    @SecurityRequirements
    public List<PostResponse> listPinned(@PathVariable UUID id) {
        return postService.listPinned(currentUser.idOrGuest(), id);
    }

    @PostMapping("/posts/{id}/shares")
    public ShareResponse share(@PathVariable UUID id) {
        return postService.share(currentUser.id(), id);
    }

    @PostMapping("/posts/{id}/poll/votes")
    public PollResponse vote(@PathVariable UUID id, @Valid @RequestBody PollVoteRequest request) {
        return postService.vote(currentUser.id(), id, request.optionId());
    }
}
