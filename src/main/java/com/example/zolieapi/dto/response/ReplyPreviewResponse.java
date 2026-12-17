package com.example.zolieapi.dto.response;

import java.util.UUID;

public record ReplyPreviewResponse(
        UUID id,
        UUID senderId,
        String senderName,
        String type,
        String text,
        boolean unavailable
) {
}
