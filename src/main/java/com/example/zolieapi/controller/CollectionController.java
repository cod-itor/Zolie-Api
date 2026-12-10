package com.example.zolieapi.controller;

import com.example.zolieapi.common.CursorPage;
import com.example.zolieapi.dto.request.CollectionItemRequest;
import com.example.zolieapi.dto.request.CollectionRequest;
import com.example.zolieapi.dto.response.CollectionResponse;
import com.example.zolieapi.dto.response.SavedItemResponse;
import com.example.zolieapi.security.CurrentUser;
import com.example.zolieapi.service.CollectionService;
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
@RequestMapping("/me/collections")
@RequiredArgsConstructor
public class CollectionController {

    private final CollectionService collectionService;
    private final CurrentUser currentUser;

    @GetMapping
    public List<CollectionResponse> list() {
        return collectionService.list(currentUser.id());
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public CollectionResponse create(@Valid @RequestBody CollectionRequest request) {
        return collectionService.create(currentUser.id(), request.name());
    }

    @PatchMapping("/{id}")
    public CollectionResponse rename(@PathVariable UUID id, @Valid @RequestBody CollectionRequest request) {
        return collectionService.rename(currentUser.id(), id, request.name());
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable UUID id) {
        collectionService.delete(currentUser.id(), id);
    }

    @GetMapping("/{id}/items")
    public CursorPage<SavedItemResponse> listItems(@PathVariable UUID id,
                                                   @RequestParam(required = false) String cursor,
                                                   @RequestParam(required = false) Integer limit) {
        return collectionService.listItems(currentUser.id(), id, cursor, limit);
    }

    @PutMapping("/{id}/items")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void addItem(@PathVariable UUID id, @Valid @RequestBody CollectionItemRequest request) {
        collectionService.addItem(currentUser.id(), id, request);
    }

    @DeleteMapping("/{id}/items")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void removeItem(@PathVariable UUID id,
                           @RequestParam(required = false) UUID postId,
                           @RequestParam(required = false) UUID reelId) {
        collectionService.removeItem(currentUser.id(), id, postId, reelId);
    }
}
