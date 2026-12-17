package com.example.zolieapi.dto.response;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.UUID;

public record ReelStatusEventResponse(
        String type,
        UUID reelId,
        @Schema(allowableValues = {"ready", "failed"}) String status
) {
}
