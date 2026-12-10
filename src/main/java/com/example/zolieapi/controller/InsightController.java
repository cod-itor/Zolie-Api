package com.example.zolieapi.controller;

import com.example.zolieapi.dto.request.PostViewsRequest;
import com.example.zolieapi.dto.response.InsightsResponse;
import com.example.zolieapi.security.CurrentUser;
import com.example.zolieapi.service.InsightService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequiredArgsConstructor
public class InsightController {

    private final InsightService insightService;
    private final CurrentUser currentUser;

    @GetMapping("/me/insights")
    public InsightsResponse getMine(@RequestParam(required = false) Integer days) {
        return insightService.getMine(currentUser.id(), days);
    }

    @PostMapping("/posts/views")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void recordPostViews(@Valid @RequestBody PostViewsRequest request) {
        insightService.recordPostViews(currentUser.id(), request.postIds());
    }
}
