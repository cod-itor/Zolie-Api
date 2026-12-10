package com.example.zolieapi.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.UUID;

@Schema(example = "{\"text\": \"Ask me anything 🙌\", \"textBackground\": \"purple\", \"audience\": \"everyone\", \"stickers\": [{\"type\": \"question\", \"prompt\": \"Where should I travel?\", \"x\": 0.5, \"y\": 0.6}]}")
public record CreateStoryRequest(
        @Schema(description = "A photo or video. Leave empty for a text moment or a shared post.") UUID mediaId,
        @Size(max = 2000) @Schema(description = "Text for a text moment, up to 500 characters.") String text,
        @Size(max = 20) String textBackground,
        @Schema(description = "Share one of my posts or a public post as a moment.") UUID sharedPostId,
        @Schema(allowableValues = {"everyone", "close_friends"}) String audience,
        @Valid @Size(max = 3) @Schema(description = "At most one sticker of each type.") List<@NotNull StickerRequest> stickers
) {
}
