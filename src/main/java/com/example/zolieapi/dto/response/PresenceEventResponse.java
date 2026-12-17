package com.example.zolieapi.dto.response;

import java.time.Instant;
import java.util.UUID;

public record PresenceEventResponse(
        String type,
        UUID userId,
        boolean online,
        Instant lastActiveAt
) {
}
