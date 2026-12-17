package com.example.zolieapi.dto.response;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.UUID;

public record ConversationEventResponse(
        UUID conversationId,
        @Schema(allowableValues = {"created", "updated", "members_changed", "removed", "pinned", "unpinned"}) String event
) {
}
