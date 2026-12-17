package com.example.zolieapi.dto.response;

import java.time.Instant;
import java.util.UUID;

public record ReadStateResponse(
        UUID userId,
        UUID lastReadMessageId,
        Instant lastReadAt,
        Instant deliveredAt
) {
}
