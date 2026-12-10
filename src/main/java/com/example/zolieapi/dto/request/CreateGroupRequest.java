package com.example.zolieapi.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.UUID;

@Schema(example = "{\"title\": \"Kampot trip 🚐\", \"memberIds\": [\"00000000-0000-0000-0000-000000000000\"]}")
public record CreateGroupRequest(
        @NotBlank @Size(max = 80) @Schema(example = "Kampot trip 🚐") String title,
        @NotEmpty @Size(max = 49) @Schema(description = "People to add (besides me).") List<@NotNull UUID> memberIds,
        @Schema(description = "Uploaded image (purpose avatar).") UUID avatarMediaId
) {
}
