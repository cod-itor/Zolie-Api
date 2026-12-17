package com.example.zolieapi.service.event;

import java.util.List;
import java.util.UUID;

public record ConversationChangedEvent(UUID conversationId, List<UUID> recipientIds, String event) {

    public static final String CREATED = "created";
    public static final String UPDATED = "updated";
    public static final String MEMBERS_CHANGED = "members_changed";
    public static final String REMOVED = "removed";
    public static final String PINNED = "pinned";
    public static final String UNPINNED = "unpinned";
}
