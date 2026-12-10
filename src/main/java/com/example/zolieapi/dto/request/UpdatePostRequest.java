package com.example.zolieapi.dto.request;

import com.fasterxml.jackson.annotation.JsonAlias;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.UUID;

@Schema(example = "{\"caption\": \"Edited caption\", \"pinned\": true}")
public record UpdatePostRequest(
        @Size(max = 9000) String caption,
        @Size(max = 20) List<@NotNull UUID> taggedUserIds,
        @Schema(allowableValues = {"public", "followers", "close_friends", "private"}) String visibility,
        UUID placeId,
        Boolean commentsEnabled,
        Boolean hideLikeCount,
        @JsonAlias("isPinned") @Schema(description = "Pin to or unpin from my profile (up to 3).") Boolean pinned
) {
}
