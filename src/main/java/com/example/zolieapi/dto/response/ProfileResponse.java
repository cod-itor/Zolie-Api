package com.example.zolieapi.dto.response;

import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record ProfileResponse(
        UUID id,
        String username,
        String displayName,
        String khmerName,
        String bio,
        String websiteUrl,
        String city,
        String avatarUrl,
        String coverUrl,
        boolean isPrivate,
        boolean isMe,
        boolean canView,
        String followStatus,
        boolean followsMe,
        boolean isBlockedByMe,
        boolean isOnline,
        int followerCount,
        int followingCount,
        int postCount,
        List<PlaceResponse> favoritePlaces,
        List<UserSummaryResponse> mutualFollowers,
        long mutualFollowerCount,
        Instant joinedAt,
        boolean verified,
        boolean isCloseFriend,
        @Schema(description = "Null for guests and on my own profile") Boolean isMutedByMe,
        @Schema(description = "Null for guests and on my own profile") Boolean isRestrictedByMe,
        @Schema(description = "What I muted; null when not muted, for guests and on my own profile")
        MuteStateResponse mute
) {
}
