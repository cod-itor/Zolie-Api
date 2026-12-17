package com.example.zolieapi.dto.response;

import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.UUID;

public record CommentResponse(
        UUID id,
        UserSummaryResponse author,
        String text,
        UUID parentId,
        long replyCount,
        int likeCount,
        boolean likedByMe,
        boolean isMine,
        boolean isAuthor,
        Instant createdAt,
        boolean edited,
        Instant editedAt,
        boolean isPinned,
        @Schema(allowableValues = {"pending_approval", "hidden"},
                description = "Only shown to the owner of the post or Reel")
        String reviewStatus
) {
}
