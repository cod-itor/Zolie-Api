package com.example.zolieapi.dto.response;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record HighlightDetailResponse(
        UUID id,
        String title,
        UserSummaryResponse owner,
        MediaItemResponse cover,
        List<StoryResponse> stories,
        Instant createdAt,
        Instant updatedAt
) {
}
