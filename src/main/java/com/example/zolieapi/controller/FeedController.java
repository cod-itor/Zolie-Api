package com.example.zolieapi.controller;

import com.example.zolieapi.common.CursorPage;
import com.example.zolieapi.dto.response.PostResponse;
import com.example.zolieapi.security.CurrentUser;
import com.example.zolieapi.security.Viewer;
import com.example.zolieapi.service.FeedService;
import com.example.zolieapi.service.PostService;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Schema;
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
    private final FeedService feedService;
    private final CurrentUser currentUser;

    @GetMapping("/home")
    public CursorPage<PostResponse> home(
            @Parameter(schema = @Schema(allowableValues = {"for_you", "following", "nearby"}, defaultValue = "for_you"))
            @RequestParam(required = false) String tab,
            @RequestParam(required = false) String cursor,
            @RequestParam(required = false) Integer limit) {
        return feedService.home(currentUser.id(), tab, cursor, limit);
    }

    @GetMapping("/public")
    @SecurityRequirements
    public CursorPage<PostResponse> publicFeed(@RequestParam(required = false) String cursor,
                                               @RequestParam(required = false) Integer limit) {
        return postService.feed(Viewer.GUEST, cursor, limit);
    }
}
