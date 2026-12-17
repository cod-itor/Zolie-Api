package com.example.zolieapi.service.event;

import com.example.zolieapi.model.Message;
import java.util.List;
import java.util.UUID;

public record MessageUpdatedEvent(Message message, List<UUID> recipientIds) {
}
