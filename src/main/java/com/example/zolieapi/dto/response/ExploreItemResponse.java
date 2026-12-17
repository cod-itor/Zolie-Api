package com.example.zolieapi.dto.response;

import io.swagger.v3.oas.annotations.media.Schema;

public record ExploreItemResponse(
        @Schema(allowableValues = {"post", "reel"}) String type,
        PostResponse post,
        ReelResponse reel
) {
}
