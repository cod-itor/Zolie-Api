package com.example.zolieapi.dto.response;

import java.util.UUID;

public record PlaceDetailResponse(
        UUID id,
        String type,
        String nameEn,
        String nameKm,
        boolean popular,
        Double latitude,
        Double longitude,
        long postCount,
        long saveCount,
        boolean savedByMe
) {
}
