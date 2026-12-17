package com.example.zolieapi.dto.response;

import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.UUID;

public record AdminUserRowResponse(
        UUID id,
        String username,
        String displayName,
        String email,
        String avatarUrl,
        String role,
        @Schema(allowableValues = {"active", "suspended", "deactivated"}) String status,
        boolean verified,
        Instant suspendedUntil,
        Instant deleteAfter,
        int followerCount,
        int postCount,
        Instant lastActiveAt,
        Instant createdAt
) {
}
