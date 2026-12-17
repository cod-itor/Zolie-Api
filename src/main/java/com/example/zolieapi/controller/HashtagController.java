package com.example.zolieapi.controller;

import com.example.zolieapi.common.CursorPage;
import com.example.zolieapi.dto.response.HashtagFollowResponse;
import com.example.zolieapi.dto.response.HashtagResponse;
import com.example.zolieapi.dto.response.PostResponse;
import com.example.zolieapi.dto.response.ReelResponse;
import com.example.zolieapi.security.CurrentUser;
import com.example.zolieapi.service.HashtagService;
import io.swagger.v3.oas.annotations.security.SecurityRequirements;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequiredArgsConstructor
public class HashtagController {

    private final HashtagService hashtagService;
    private final CurrentUser currentUser;

    @GetMapping("/hashtags/trending")
    public List<HashtagResponse> trending() {
        return hashtagService.trending();
    }

    @GetMapping("/hashtags")
    @SecurityRequirements
    public List<HashtagResponse> search(@RequestParam(required = false) String q) {
        return hashtagService.search(q);
    }

    @GetMapping("/hashtags/{tag}/posts")
    @SecurityRequirements
    public CursorPage<PostResponse> listPosts(@PathVariable String tag,
                                              @RequestParam(required = false) String cursor,
                                              @RequestParam(required = false) Integer limit) {
        return hashtagService.listPosts(currentUser.idOrGuest(), tag, cursor, limit);
    }

    @GetMapping("/hashtags/{tag}/reels")
    @SecurityRequirements
    public CursorPage<ReelResponse> listReels(@PathVariable String tag,
                                              @RequestParam(required = false) String cursor,
                                              @RequestParam(required = false) Integer limit) {
        return hashtagService.listReels(currentUser.idOrGuest(), tag, cursor, limit);
    }

    @PutMapping("/hashtags/{tag}/follow")
    public HashtagFollowResponse follow(@PathVariable String tag) {
        return hashtagService.follow(currentUser.id(), tag);
    }

    @DeleteMapping("/hashtags/{tag}/follow")
    public HashtagFollowResponse unfollow(@PathVariable String tag) {
        return hashtagService.unfollow(currentUser.id(), tag);
    }

    @GetMapping("/me/hashtags")
    public List<HashtagResponse> listFollowed() {
        return hashtagService.listFollowed(currentUser.id());
    }
}
