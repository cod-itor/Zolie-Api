package com.example.zolieapi.controller;

import com.example.zolieapi.dto.request.HighlightRequest;
import com.example.zolieapi.dto.response.HighlightDetailResponse;
import com.example.zolieapi.dto.response.HighlightResponse;
import com.example.zolieapi.security.CurrentUser;
import com.example.zolieapi.service.HighlightService;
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
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequiredArgsConstructor
public class HighlightController {

    private final HighlightService highlightService;
    private final CurrentUser currentUser;

    @PostMapping("/me/highlights")
    @ResponseStatus(HttpStatus.CREATED)
    public HighlightResponse create(@Valid @RequestBody HighlightRequest request) {
        return highlightService.create(currentUser.id(), request);
    }

    @PatchMapping("/me/highlights/{id}")
    public HighlightResponse update(@PathVariable UUID id, @Valid @RequestBody HighlightRequest request) {
        return highlightService.update(currentUser.id(), id, request);
    }

    @DeleteMapping("/me/highlights/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable UUID id) {
        highlightService.delete(currentUser.id(), id);
    }

    @PutMapping("/me/highlights/{id}/stories/{storyId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void addStory(@PathVariable UUID id, @PathVariable UUID storyId) {
        highlightService.addStory(currentUser.id(), id, storyId);
    }

    @DeleteMapping("/me/highlights/{id}/stories/{storyId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void removeStory(@PathVariable UUID id, @PathVariable UUID storyId) {
        highlightService.removeStory(currentUser.id(), id, storyId);
    }

    @GetMapping("/users/{id}/highlights")
    public List<HighlightResponse> listByUser(@PathVariable UUID id) {
        return highlightService.listByUser(currentUser.id(), id);
    }

    @GetMapping("/highlights/{id}")
    public HighlightDetailResponse get(@PathVariable UUID id) {
        return highlightService.get(currentUser.id(), id);
    }
}
