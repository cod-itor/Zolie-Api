package com.example.zolieapi.dto.response;

import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record ConversationResponse(
        UUID id,
        @Schema(allowableValues = {"regular", "dating", "group"}) String type,
        UserSummaryResponse otherUser,
        boolean otherUserOnline,
        String title,
        String avatarUrl,
        long memberCount,
        String myRole,
        MessageResponse lastMessage,
        long unreadCount,
        boolean isRequest,
        boolean muted,
        UUID matchId,
        Instant lastMessageAt,
        Instant createdAt,
        boolean pinned,
        Instant otherUserLastActiveAt,
        List<ReadStateResponse> readStates
) {
}
