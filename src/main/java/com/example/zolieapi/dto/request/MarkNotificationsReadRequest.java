package com.example.zolieapi.dto.request;

import java.util.UUID;

public record MarkNotificationsReadRequest(
        UUID upToId
) {
}
