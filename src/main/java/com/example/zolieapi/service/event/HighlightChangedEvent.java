package com.example.zolieapi.service.event;

import java.util.UUID;

public record HighlightChangedEvent(UUID ownerId, UUID highlightId, String change) {

    public static final String CREATED = "created";
    public static final String UPDATED = "updated";
    public static final String DELETED = "deleted";
}
