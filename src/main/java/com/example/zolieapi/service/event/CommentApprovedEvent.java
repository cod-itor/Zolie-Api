package com.example.zolieapi.service.event;

import java.util.UUID;

public record CommentApprovedEvent(UUID commentId, UUID postId, UUID reelId, UUID ownerId) {
}
