package com.example.zolieapi.dto.response;

import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record GroupedNotificationResponse(
        @Schema(description = "Id of the newest notification in the group; use it with POST /notifications/read")
        UUID id,
        String type,
        UserSummaryResponse actor,
        @Schema(description = "Up to 3 people, newest first") List<UserSummaryResponse> actors,
        @Schema(description = "How many different people are in the group") long actorCount,
        String targetType,
        UUID targetId,
        @Schema(description = "Parent post of the target (comment on a post, or the post itself); null otherwise")
        UUID postId,
        @Schema(description = "Parent Clip of the target (comment on a Clip, or the Clip itself); null otherwise")
        UUID reelId,
        @Schema(description = "Parent story of the target (sticker, or the story itself); null otherwise")
        UUID storyId,
        boolean read,
        Instant createdAt
) {
}
