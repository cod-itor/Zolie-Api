package com.example.zolieapi.dto.response;

import java.time.Instant;
import java.util.UUID;

public record AdminActionResponse(
        UUID id,
        String action,
        UserSummaryResponse admin,
        String targetType,
        UUID targetId,
        UserSummaryResponse targetUser,
        UUID reportId,
        String note,
        Instant createdAt
) {
}
