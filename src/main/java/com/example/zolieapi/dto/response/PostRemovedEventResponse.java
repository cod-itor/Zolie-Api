package com.example.zolieapi.dto.response;

import java.util.UUID;

public record PostRemovedEventResponse(
        String type,
        UUID postId
) {
}
