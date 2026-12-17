package com.example.zolieapi.dto.response;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.UUID;

public record NewCommentEventResponse(
        String type,
        @Schema(allowableValues = {"post", "reel"}) String targetType,
        UUID id,
        UUID commentId,
        UUID parentId
) {
}
