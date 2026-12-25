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
        Boolean isMe,
        @Schema(nullable = true)
        Boolean hasActiveStory,
        @Schema(nullable = true)
        Boolean hasUnseenStory
) {
    public UserSummaryResponse(UUID id, String username, String displayName, String avatarUrl, boolean verified,
                               String followStatus, Boolean isMe) {
        this(id, username, displayName, avatarUrl, verified, followStatus, isMe, null, null);
    }

    public UserSummaryResponse(UUID id, String username, String displayName, String avatarUrl, boolean verified) {
        this(id, username, displayName, avatarUrl, verified, null, null, null, null);
    }

    public UserSummaryResponse withStories(boolean active, boolean unseen) {
        return new UserSummaryResponse(id, username, displayName, avatarUrl, verified, followStatus, isMe, active,
                unseen);
    }
}
