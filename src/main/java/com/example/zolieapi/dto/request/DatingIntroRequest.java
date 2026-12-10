package com.example.zolieapi.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.UUID;

@Schema(example = "{\"toUserId\": \"00000000-0000-0000-0000-000000000000\", \"message\": \"Hi! I love Kampot too.\"}")
public record DatingIntroRequest(
        @NotNull UUID toUserId,
        @NotBlank @Size(max = 500) @Schema(example = "Hi! I love Kampot too.") String message,
        @Schema(description = "The prompt answer being sparked, if any.") UUID promptAnswerId
) {
}
