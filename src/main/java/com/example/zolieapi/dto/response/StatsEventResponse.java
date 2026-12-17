package com.example.zolieapi.dto.response;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;
import java.util.UUID;

public record StatsEventResponse(
        String type,
        @Schema(allowableValues = {"post", "reel"}) String targetType,
        UUID id,
        long likeCount,
        long commentCount,
        List<String> topReactions
) {
}
