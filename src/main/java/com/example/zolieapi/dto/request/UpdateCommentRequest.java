package com.example.zolieapi.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

@Schema(example = "{\"text\": \"Beautiful sunset! @sophea\"}")
public record UpdateCommentRequest(
        @NotBlank @Size(max = 4000) String text
) {
}
