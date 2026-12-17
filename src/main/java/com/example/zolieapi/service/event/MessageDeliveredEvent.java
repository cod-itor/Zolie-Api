package com.example.zolieapi.service.event;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record MessageDeliveredEvent(UUID conversationId, UUID userId, List<UUID> recipientIds, Instant deliveredUpTo) {
}
