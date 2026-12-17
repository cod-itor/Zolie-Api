package com.example.zolieapi.controller;

import com.example.zolieapi.common.CursorPage;
import com.example.zolieapi.dto.response.ExploreItemResponse;
import com.example.zolieapi.dto.response.InterestChipResponse;
import com.example.zolieapi.security.CurrentUser;
import com.example.zolieapi.service.FeedService;
import io.swagger.v3.oas.annotations.security.SecurityRequirements;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/explore")
@RequiredArgsConstructor
public class ExploreController {

    private final FeedService feedService;
    private final CurrentUser currentUser;

    @GetMapping
    @SecurityRequirements
    public CursorPage<ExploreItemResponse> explore(@RequestParam(required = false) Integer interest,
                                                   @RequestParam(required = false) String cursor,
                                                   @RequestParam(required = false) Integer limit) {
        return feedService.explore(currentUser.idOrGuest(), interest, cursor, limit);
    }

    @GetMapping("/interests")
    @SecurityRequirements
    public List<InterestChipResponse> interests() {
        return feedService.exploreInterests(currentUser.idOrGuest());
    }
}
