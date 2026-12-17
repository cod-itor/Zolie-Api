package com.example.zolieapi.controller;

import com.example.zolieapi.common.CursorPage;
import com.example.zolieapi.dto.response.PlaceDetailResponse;
import com.example.zolieapi.dto.response.PlaceResponse;
import com.example.zolieapi.dto.response.PostResponse;
import com.example.zolieapi.dto.response.SaveResponse;
import com.example.zolieapi.security.CurrentUser;
import com.example.zolieapi.service.FeedService;
import com.example.zolieapi.service.PlaceService;
import io.swagger.v3.oas.annotations.security.SecurityRequirements;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequiredArgsConstructor
public class PlaceController {

    private final PlaceService placeService;
    private final FeedService feedService;
    private final CurrentUser currentUser;

    @GetMapping("/places")
    @SecurityRequirements
    public List<PlaceResponse> search(@RequestParam(required = false) String q) {
        return placeService.search(q);
    }

    @GetMapping("/places/popular")
    @SecurityRequirements
    public List<PlaceResponse> listPopular() {
        return placeService.listPopular();
    }

    @GetMapping("/places/{id}")
    @SecurityRequirements
    public PlaceDetailResponse get(@PathVariable UUID id) {
        return placeService.detail(currentUser.idOrGuest(), id);
    }

    @GetMapping("/places/{id}/posts")
    @SecurityRequirements
    public CursorPage<PostResponse> listPosts(@PathVariable UUID id,
                                              @RequestParam(required = false) String cursor,
                                              @RequestParam(required = false) Integer limit) {
        return feedService.placePosts(currentUser.idOrGuest(), id, cursor, limit);
    }

    @PutMapping("/places/{id}/save")
    public SaveResponse save(@PathVariable UUID id) {
        return placeService.save(currentUser.id(), id);
    }

    @DeleteMapping("/places/{id}/save")
    public SaveResponse unsave(@PathVariable UUID id) {
        return placeService.unsave(currentUser.id(), id);
    }

    @GetMapping("/me/places")
    public List<PlaceResponse> listSaved() {
        return placeService.listSaved(currentUser.id());
    }
}
