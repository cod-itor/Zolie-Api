package com.example.zolieapi.dto.response;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;

public record SuggestionGroupResponse(
        @Schema(nullable = true, description = "Null for the Popular on Zolie group") InterestResponse interest,
        String title,
        String titleKm,
        List<SuggestionItemResponse> items
) {
}
