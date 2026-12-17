package com.example.zolieapi.service.event;

import java.util.UUID;

public record LinkPreviewRequestedEvent(UUID messageId, String url) {
}
