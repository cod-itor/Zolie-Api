package com.example.zolieapi.dto.response;

import java.util.List;

public record ReactionsResponse(
        List<ReactorResponse> items,
        String nextCursor,
        List<ReactionCountResponse> counts
) {
}
