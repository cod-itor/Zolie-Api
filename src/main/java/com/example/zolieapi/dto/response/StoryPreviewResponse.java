package com.example.zolieapi.dto.response;

import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.UUID;

@Schema(name = "StoryPreview")
public record StoryPreviewResponse(
        UUID storyId,
        @Schema(allowableValues = {"image", "video", "text", "shared"})
        String kind,
        @Schema(nullable = true)
        String thumbnailUrl,
        @Schema(nullable = true)
        String textBackground,
        @Schema(nullable = true)
        String text,
        Instant createdAt
) {
}
