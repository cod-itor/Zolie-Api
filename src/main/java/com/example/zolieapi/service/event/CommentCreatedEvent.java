package com.example.zolieapi.service.event;

import java.util.UUID;

public record CommentCreatedEvent(String targetType, UUID id, UUID commentId, UUID parentId, UUID commenterId) {
}
