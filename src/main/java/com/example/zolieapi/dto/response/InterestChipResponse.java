package com.example.zolieapi.dto.response;

public record InterestChipResponse(
        int id,
        String nameEn,
        String nameKm,
        long count,
        boolean isMine
) {
}
