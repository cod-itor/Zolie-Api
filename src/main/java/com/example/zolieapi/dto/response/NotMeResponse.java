package com.example.zolieapi.dto.response;

public record NotMeResponse(
        boolean sessionsRevoked,
        boolean resetPasswordSuggested,
        String message
) {
}
