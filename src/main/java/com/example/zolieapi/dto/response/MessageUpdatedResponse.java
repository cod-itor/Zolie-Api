package com.example.zolieapi.dto.response;

public record MessageUpdatedResponse(
        String event,
        MessageResponse message
) {
}
