package com.example.zolieapi.dto.response;

import java.time.Instant;

public record MuteResponse(
        UserSummaryResponse user,
        boolean posts,
        boolean stories,
        boolean notes,
        Instant mutedAt
) {
}
