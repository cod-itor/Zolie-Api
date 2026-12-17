package com.example.zolieapi.service.event;

import java.util.UUID;

public record CommentPinChangedEvent(UUID postId, UUID reelId, UUID commentId, UUID ownerId) {
}
