package com.example.zolieapi.service;

import com.example.zolieapi.dto.response.OnboardingSuggestionsResponse;
import com.example.zolieapi.dto.response.SuggestionsResponse;
import java.util.UUID;

public interface SuggestionService {

    SuggestionsResponse suggestPeople(UUID viewerId, Integer limit);

    OnboardingSuggestionsResponse suggestFollowsForOnboarding(UUID viewerId);
}
