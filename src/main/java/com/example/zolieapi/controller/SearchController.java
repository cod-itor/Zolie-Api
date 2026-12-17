package com.example.zolieapi.controller;

import com.example.zolieapi.common.CursorPage;
import com.example.zolieapi.security.CurrentUser;
import com.example.zolieapi.service.SearchService;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.security.SecurityRequirements;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequiredArgsConstructor
public class SearchController {

    private final SearchService searchService;
    private final CurrentUser currentUser;

    @GetMapping("/search")
    @SecurityRequirements
    public CursorPage<?> search(
            @RequestParam String q,
            @Parameter(schema = @Schema(allowableValues = {"users", "posts", "reels", "hashtags", "places"}))
            @RequestParam(defaultValue = "users") String type,
            @RequestParam(required = false) String cursor,
            @RequestParam(required = false) Integer limit,
            HttpServletRequest request) {
        return searchService.search(currentUser.idOrGuest(), request.getRemoteAddr(), q, type, cursor, limit);
    }
}
