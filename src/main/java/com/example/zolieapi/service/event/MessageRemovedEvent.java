package com.example.zolieapi.service.event;

import java.util.List;
import java.util.UUID;

public record MessageRemovedEvent(UUID conversationId, UUID messageId, List<UUID> recipientIds, boolean forEveryone) {
}
