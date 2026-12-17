package com.example.zolieapi.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.time.Instant;

@Schema(example = "{\"action\": \"dismiss\", \"note\": \"Not a violation\"}")
public record ModerationActionRequest(
        @NotBlank @Schema(allowableValues = {"remove", "warn", "suspend", "unsuspend", "dismiss"}) String action,
        Instant suspendedUntil,
        @Size(max = 500) String note
) {
}
