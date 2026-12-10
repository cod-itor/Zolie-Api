package com.example.zolieapi.dto.response;

import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

public record MeResponse(
        UUID id,
        String username,
        String displayName,
        String khmerName,
        String bio,
        String websiteUrl,
        String city,
        String avatarUrl,
        String coverUrl,
        String email,
        String accountType,
        String role,
        @Schema(allowableValues = {"active", "suspended"}) String status,
        Instant suspendedUntil,
        @Schema(allowableValues = {"teen", "adult"}) String ageGroup,
        @Schema(description = "Only returned to the account owner. It cannot be changed.") LocalDate dateOfBirth,
        int followerCount,
        int followingCount,
        int postCount,
        List<PlaceResponse> favoritePlaces,
        SettingsResponse settings,
        DatingSummaryResponse dating,
        Instant deleteAfter,
        Instant createdAt
) {
}
