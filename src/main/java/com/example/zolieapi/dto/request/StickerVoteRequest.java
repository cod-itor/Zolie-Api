package com.example.zolieapi.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;

public record StickerVoteRequest(
        @NotNull @Schema(description = "Index of the chosen option, starting at 0", example = "1") Integer option
) {
}
