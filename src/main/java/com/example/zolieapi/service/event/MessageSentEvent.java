package com.example.zolieapi.service.event;

import com.example.zolieapi.model.Message;
import java.util.List;
import java.util.Set;
import java.util.UUID;

public record MessageSentEvent(Message message, List<UUID> recipientIds, Set<UUID> mutedRecipientIds,
                               Set<UUID> pendingFirstRecipientIds, String groupTitle) {
}
