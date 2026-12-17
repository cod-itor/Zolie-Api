package com.example.zolieapi.dto.response;

import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.UUID;

public record ActivityResponse(
        @Schema(allowableValues = {"like", "reaction", "comment"}) String type,
        @Schema(allowableValues = {"post", "reel", "comment"}) String targetType,
        UUID targetId,
        UUID postId,
        UUID reelId,
        UUID commentId,
        String reaction,
        String text,
        @Schema(example = "/posts/7f6c2a1e-1111-4a3b-9c55-0d3f1f1a2b3c") String link,
        Instant createdAt
) {
}
