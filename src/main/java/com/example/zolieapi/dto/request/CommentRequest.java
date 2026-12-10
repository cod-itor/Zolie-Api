package com.example.zolieapi.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.util.UUID;

@Schema(example = "{\"text\": \"Beautiful! @sophea look at this\"}")
public record CommentRequest(
        @NotBlank @Size(max = 4000) @Schema(example = "Beautiful! @sophea look at this") String text,
        @Schema(description = "Set to reply to a comment.") UUID parentId
) {
}
