package com.example.zolieapi.dto.response;

import java.util.UUID;

public record MessageRemovedResponse(
        String event,
        UUID conversationId,
        UUID messageId,
        boolean forEveryone
) {
}
