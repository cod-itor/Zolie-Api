package com.example.zolieapi.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.UUID;

@Schema(example = "{\"postId\": \"00000000-0000-0000-0000-000000000000\"}")
public record CollectionItemRequest(
        UUID postId,
        UUID reelId
) {
}
