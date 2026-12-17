package com.example.zolieapi.service.event;

import java.util.UUID;

public record StoryReactionEvent(UUID storyId, UUID authorId, UUID userId, String reaction, UUID messageId,
                                 UUID replacedMessageId) {
}
