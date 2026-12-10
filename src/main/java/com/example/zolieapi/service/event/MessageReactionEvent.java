package com.example.zolieapi.service.event;

import java.util.List;
import java.util.UUID;

public record MessageReactionEvent(UUID conversationId, UUID messageId, UUID userId, List<UUID> recipientIds,
                                   String emoji) {
}
