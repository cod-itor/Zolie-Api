package com.example.zolieapi.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.UUID;

@Schema(example = "{\"videoMediaId\": \"00000000-0000-0000-0000-000000000000\", \"caption\": \"Bousra waterfall 💦\", \"visibility\": \"public\"}")
public record CreateReelRequest(
        @NotNull UUID videoMediaId,
        @Size(max = 9000) String caption,
        @Schema(allowableValues = {"public", "followers", "close_friends", "private"}) String visibility,
        UUID placeId,
        @Schema(description = "Leave empty to create an original sound.") UUID soundId,
        Boolean commentsEnabled,
        @Size(max = 20) List<@NotNull UUID> taggedUserIds
) {
}
