package com.example.zolieapi.service.event;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record ConversationReadEvent(UUID conversationId, UUID readerId, List<UUID> recipientIds, Instant readUpTo) {
}
