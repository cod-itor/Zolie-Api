package com.example.zolieapi.dto.response;

import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.UUID;

@Schema(name = "CommentPreview")
public record CommentPreviewResponse(
        UUID id,
        UserSummaryResponse author,
        String text,
        int likeCount,
        Instant createdAt
) {
}
