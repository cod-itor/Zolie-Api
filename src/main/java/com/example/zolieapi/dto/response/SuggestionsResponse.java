package com.example.zolieapi.dto.response;

import java.util.List;

public record SuggestionsResponse(
        List<SuggestionItemResponse> items
) {
}
