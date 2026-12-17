package com.example.zolieapi.dto.response;

public record MuteStateResponse(
        boolean posts,
        boolean stories,
        boolean notes
) {
}
