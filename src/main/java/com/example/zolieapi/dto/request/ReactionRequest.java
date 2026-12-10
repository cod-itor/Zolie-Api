package com.example.zolieapi.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;

public record ReactionRequest(
        @Schema(allowableValues = {"🙏", "💜", "😂", "🔥", "👏", "😍", "😮"}, description = "Defaults to 💜 on posts and Reels.", example = "🙏") String reaction
) {
}
