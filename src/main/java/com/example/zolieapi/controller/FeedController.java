package com.example.zolieapi.controller;

import com.example.zolieapi.common.CursorPage;
import com.example.zolieapi.dto.response.PostResponse;
import com.example.zolieapi.security.CurrentUser;
import com.example.zolieapi.security.Viewer;
import com.example.zolieapi.service.PostService;
import io.swagger.v3.oas.annotations.security.SecurityRequirements;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/feed")
@RequiredArgsConstructor
public class FeedController {

    private final PostService postService;
    private final CurrentUser currentUser;

    @GetMapping("/home")
    public CursorPage<PostResponse> home(@RequestParam(required = false) String cursor,
                                         @RequestParam(required = false) Integer limit) {
        return postService.feed(currentUser.id(), cursor, limit);
    }

    @GetMapping("/public")
    @SecurityRequirements
    public CursorPage<PostResponse> publicFeed(@RequestParam(required = false) String cursor,
                                               @RequestParam(required = false) Integer limit) {
        return postService.feed(Viewer.GUEST, cursor, limit);
    }
}
