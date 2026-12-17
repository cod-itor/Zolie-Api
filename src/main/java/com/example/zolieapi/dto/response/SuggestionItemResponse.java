package com.example.zolieapi.dto.response;

import io.swagger.v3.oas.annotations.media.Schema;

public record SuggestionItemResponse(
        UserSummaryResponse user,
        @Schema(allowableValues = {"interest", "nearby", "mutual", "follows_you", "popular"}) String reason,
        @Schema(example = "Followed by Dara + 2") String reasonLabel,
        @Schema(nullable = true, description = "Only for reason mutual") String mutualName,
        @Schema(nullable = true, description = "Only for reason mutual") Long mutualCount
) {
}
