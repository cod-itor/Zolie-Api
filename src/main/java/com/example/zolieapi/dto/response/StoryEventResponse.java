package com.example.zolieapi.dto.response;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.UUID;

public record StoryEventResponse(
        @Schema(allowableValues = {"new_story", "story_removed"}) String type,
        UUID storyId,
        UUID authorId
) {
}
