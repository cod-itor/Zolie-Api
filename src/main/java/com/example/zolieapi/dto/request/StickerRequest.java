package com.example.zolieapi.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record StickerRequest(
        @NotBlank @Schema(allowableValues = {"question", "emoji_slider", "countdown", "poll", "quiz", "link", "mention"}) String type,
        @Size(max = 100) String prompt,
        @Size(max = 16) String emoji,
        Instant endsAt,
        @Schema(example = "0.5") Float x,
        @Schema(example = "0.5") Float y,
        Float scale,
        Float rotation,
        @Schema(description = "poll and quiz: 2 to 4 choices of at most 40 characters")
        @Size(max = 4) List<@NotNull @Size(max = 160) String> options,
        @Schema(description = "quiz: index of the right choice, starting at 0") Integer correctOption,
        @Schema(description = "link: an http or https address", example = "https://zolie.app") @Size(max = 500) String url,
        @Schema(description = "mention: the account to mention") UUID userId
) {
}
