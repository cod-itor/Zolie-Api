package com.example.zolieapi.dto.response;

public record ReactorResponse(
        UserSummaryResponse user,
        String reaction
) {
}
