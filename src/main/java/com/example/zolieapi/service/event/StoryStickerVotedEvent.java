package com.example.zolieapi.service.event;

import java.util.UUID;

public record StoryStickerVotedEvent(UUID storyId, UUID stickerId, UUID authorId, UUID voterId, int option) {
}
