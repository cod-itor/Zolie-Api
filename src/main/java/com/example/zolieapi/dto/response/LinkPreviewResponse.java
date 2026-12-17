package com.example.zolieapi.dto.response;

public record LinkPreviewResponse(
        String url,
        String title,
        String description,
        String imageUrl
) {
}
