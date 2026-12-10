package com.example.zolieapi.dto.response;

import java.time.Instant;

public record GroupMemberResponse(
        UserSummaryResponse user,
        String role,
        boolean isRequest,
        Instant joinedAt
) {
}
