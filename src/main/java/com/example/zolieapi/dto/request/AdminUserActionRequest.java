package com.example.zolieapi.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.time.Instant;

@Schema(example = "{\"action\": \"warn\", \"note\": \"Spam in comments\"}")
public record AdminUserActionRequest(
        @NotBlank @Schema(allowableValues = {"warn", "suspend", "unsuspend", "verify", "unverify", "force_logout"})
        String action,
        Instant suspendedUntil,
        @Size(max = 500) String note
) {
}
