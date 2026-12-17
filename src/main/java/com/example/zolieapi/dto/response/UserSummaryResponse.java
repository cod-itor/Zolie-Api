package com.example.zolieapi.dto.response;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.UUID;

public record UserSummaryResponse(
        UUID id,
        String username,
        String displayName,
        String avatarUrl,
        boolean verified,
        @Schema(nullable = true, allowableValues = {"none", "requested", "following"},
                description = "Set on user lists (followers, following, likers, search, Clip author); null elsewhere")
        String followStatus,
        @Schema(nullable = true, description = "Set together with followStatus; null elsewhere")
        Boolean isMe
) {

    public UserSummaryResponse(UUID id, String username, String displayName, String avatarUrl, boolean verified) {
        this(id, username, displayName, avatarUrl, verified, null, null);
    }
}
