package com.example.zolieapi.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.UUID;

@Schema(example = "{\"title\": \"Kampot\", \"storyIds\": [\"7f8d2c1e-4b5a-4c3d-9e8f-1a2b3c4d5e6f\"]}")
public record HighlightRequest(
        @Size(max = 160) @Schema(description = "At most 40 characters") String title,
        @Schema(description = "A photo uploaded with purpose story") UUID coverMediaId,
        @Schema(description = "One of my stories to use as the cover") UUID coverStoryId,
        @Schema(description = "Only when creating: my stories to put in the highlight")
        @Size(max = 100) List<@NotNull UUID> storyIds
) {
}
