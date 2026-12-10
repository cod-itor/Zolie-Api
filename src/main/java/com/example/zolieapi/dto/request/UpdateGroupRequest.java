package com.example.zolieapi.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Size;
import java.util.UUID;

@Schema(example = "{\"title\": \"Kampot weekend 🌅\"}")
public record UpdateGroupRequest(
        @Size(max = 80) String title,
        UUID avatarMediaId
) {
}
