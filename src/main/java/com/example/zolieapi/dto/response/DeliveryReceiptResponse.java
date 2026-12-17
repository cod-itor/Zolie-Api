package com.example.zolieapi.dto.response;

import java.time.Instant;
import java.util.UUID;

public record DeliveryReceiptResponse(
        String type,
        UUID conversationId,
        UUID userId,
        Instant deliveredUpTo
) {
}
