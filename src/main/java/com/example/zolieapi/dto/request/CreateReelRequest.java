package com.example.zolieapi.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.UUID;

@Schema(example = "{\"videoMediaId\": \"00000000-0000-0000-0000-000000000000\", \"caption\": \"Bousra waterfall 💦\", \"visibility\": \"public\", \"trimStartMs\": 2000, \"trimEndMs\": 32000, \"coverTimeMs\": 5000}")
public record CreateReelRequest(
        @NotNull UUID videoMediaId,
        @Size(max = 9000) String caption,
        @Schema(allowableValues = {"public", "followers", "close_friends", "private"}) String visibility,
        UUID placeId,
        UUID soundId,
        Boolean commentsEnabled,
        @Size(max = 20) List<@NotNull UUID> taggedUserIds,
        @Min(0) @Schema(example = "2000") Integer trimStartMs,
        @Min(1) @Schema(example = "32000") Integer trimEndMs,
        @Min(0) @Schema(example = "5000") Integer coverTimeMs
) {
}
