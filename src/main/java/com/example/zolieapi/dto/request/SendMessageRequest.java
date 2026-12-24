package com.example.zolieapi.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.UUID;

@Schema(example = "{\"clientMessageId\": \"0b7f2c1e-6f0a-4c2e-9a53-2f6f1d2b7a10\", \"type\": \"text\", \"text\": \"Hello!\"}")
public record SendMessageRequest(
        UUID clientMessageId,
        @Schema(allowableValues = {"text", "image", "voice", "video", "shared_post", "shared_reel"}, example = "text") String type,
        @Schema(example = "Hello!") String text,
        UUID mediaId,
        UUID sharedPostId,
        UUID sharedReelId,
        UUID replyToMessageId
) {
}
