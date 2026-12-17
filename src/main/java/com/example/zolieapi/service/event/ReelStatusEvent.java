package com.example.zolieapi.service.event;

import java.util.UUID;

public record ReelStatusEvent(UUID reelId, UUID authorId, String status) {

    public static final String READY = "ready";
    public static final String FAILED = "failed";
}
