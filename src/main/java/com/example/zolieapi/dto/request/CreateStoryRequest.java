package com.example.zolieapi.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.UUID;

@Schema(example = "{\"text\": \"Ask me anything 🙌\", \"textBackground\": \"purple\", \"audience\": \"everyone\", \"stickers\": [{\"type\": \"question\", \"prompt\": \"Where should I travel?\", \"x\": 0.5, \"y\": 0.6}]}")
public record CreateStoryRequest(
        UUID mediaId,
        @Size(max = 2000) String text,
        @Size(max = 20) String textBackground,
        UUID sharedPostId,
        @Schema(allowableValues = {"everyone", "close_friends"}) String audience,
        @Size(max = 10) List<@NotNull @Valid StickerRequest> stickers,
        UUID sharedReelId
) {
}
