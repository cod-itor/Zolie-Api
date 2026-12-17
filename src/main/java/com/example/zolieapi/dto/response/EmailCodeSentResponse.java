package com.example.zolieapi.dto.response;

public record EmailCodeSentResponse(long expiresInSeconds, long resendAfterSeconds) {
}
