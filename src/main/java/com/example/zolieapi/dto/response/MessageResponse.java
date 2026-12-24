package com.example.zolieapi.dto.response;

import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record MessageResponse(
        UUID id,
        UUID conversationId,
        UUID senderId,
        UserSummaryResponse sender,
        UUID clientMessageId,
        @Schema(allowableValues = {"text", "image", "voice", "video", "shared_post", "shared_reel", "intro", "story_reply", "system"}) String type,
        String text,
        MediaItemResponse media,
        UUID storyId,
        UUID sharedPostId,
        UUID sharedReelId,
        List<MessageReactionResponse> reactions,
        Instant createdAt,
        ReplyPreviewResponse replyTo,
        boolean forwarded,
        boolean edited,
        Instant editedAt,
        boolean removed,
        LinkPreviewResponse linkPreview,
        String storyReaction,
        @Schema(description = "Ready-made one-line preview for voice and video messages, such as \"🎥 Video\" or \"🎤 Voice message (0:12)\"; null for other types")
        String preview
) {
}
