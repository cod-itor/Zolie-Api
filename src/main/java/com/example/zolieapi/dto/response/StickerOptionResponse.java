package com.example.zolieapi.dto.response;

public record StickerOptionResponse(
        int index,
        String text,
        Integer voteCount,
        Integer percent
) {
}
