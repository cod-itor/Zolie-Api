package com.example.zolieapi.dto.response;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.UUID;

public record BulkFollowItemResponse(
        UUID userId,
        @Schema(allowableValues = {"none", "requested", "following"}) String followStatus
) {
}
