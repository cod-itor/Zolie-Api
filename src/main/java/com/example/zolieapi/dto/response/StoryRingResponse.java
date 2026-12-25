package com.example.zolieapi.dto.response;

import io.swagger.v3.oas.annotations.media.Schema;

public record StoryRingResponse(
        UserSummaryResponse user,
        boolean hasUnseen,
        boolean isCloseFriends,
        long storyCount,
        @Schema(nullable = true)
        StoryPreviewResponse preview
) {
}
