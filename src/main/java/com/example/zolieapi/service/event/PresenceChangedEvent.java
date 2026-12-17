package com.example.zolieapi.service.event;

import java.util.UUID;

public record PresenceChangedEvent(UUID userId, boolean online) {
}
