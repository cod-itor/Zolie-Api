package com.example.zolieapi.dto.request;

import java.util.UUID;

public record ReadRequest(
        UUID lastReadMessageId
) {
}
