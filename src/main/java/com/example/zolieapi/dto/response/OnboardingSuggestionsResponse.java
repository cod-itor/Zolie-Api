package com.example.zolieapi.dto.response;

import java.util.List;

public record OnboardingSuggestionsResponse(
        List<SuggestionGroupResponse> groups
) {
}
