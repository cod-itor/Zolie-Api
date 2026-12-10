package com.example.zolieapi.dto.response;

import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.UUID;

public record ConversationResponse(
        UUID id,
        @Schema(allowableValues = {"regular", "dating", "group"}) String type,
        @Schema(description = "The other person in a one-to-one chat. Empty for groups.") UserSummaryResponse otherUser,
        boolean otherUserOnline,
        @Schema(description = "Group name. Empty for one-to-one chats.") String title,
        String avatarUrl,
        long memberCount,
        @Schema(description = "My role in a group: owner, admin or member.") String myRole,
        MessageResponse lastMessage,
        long unreadCount,
        boolean isRequest,
        boolean muted,
        UUID matchId,
        Instant lastMessageAt,
        Instant createdAt
) {
}
