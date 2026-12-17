package com.example.zolieapi.dto.response;

import java.time.Instant;
import java.util.UUID;

public record NewPostEventResponse(
        String type,
        UUID postId,
        UUID authorId,
        Instant createdAt
) {
}
