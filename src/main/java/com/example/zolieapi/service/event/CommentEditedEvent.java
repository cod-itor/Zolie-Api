package com.example.zolieapi.service.event;

import java.util.UUID;

public record CommentEditedEvent(UUID commentId, UUID postId, UUID reelId, UUID authorId) {
}
