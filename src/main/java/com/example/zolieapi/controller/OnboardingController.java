package com.example.zolieapi.controller;

import com.example.zolieapi.dto.request.BulkFollowRequest;
import com.example.zolieapi.dto.response.BulkFollowResponse;
import com.example.zolieapi.dto.response.OnboardingSuggestionsResponse;
import com.example.zolieapi.dto.response.SuggestionsResponse;
import com.example.zolieapi.security.CurrentUser;
import com.example.zolieapi.service.FollowService;
import com.example.zolieapi.service.SuggestionService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequiredArgsConstructor
public class OnboardingController {

    private final SuggestionService suggestionService;
    private final FollowService followService;
    private final CurrentUser currentUser;

    @GetMapping("/users/suggested")
    public SuggestionsResponse suggestedPeople(@RequestParam(required = false) Integer limit) {
        return suggestionService.suggestPeople(currentUser.id(), limit);
    }

    @GetMapping("/onboarding/suggested-follows")
    public OnboardingSuggestionsResponse suggestedFollows() {
        return suggestionService.suggestFollowsForOnboarding(currentUser.id());
    }

    @PostMapping("/me/follows/bulk")
    public BulkFollowResponse followMany(@Valid @RequestBody BulkFollowRequest request) {
        return followService.followMany(currentUser.id(), request.userIds());
    }
}
