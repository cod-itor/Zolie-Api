package com.example.zolieapi.dto.response;

import java.time.Instant;
import java.util.UUID;

public record HighlightResponse(
        UUID id,
        String title,
        MediaItemResponse cover,
        long storyCount,
        Instant createdAt,
        Instant updatedAt
) {
}
