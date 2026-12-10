package com.example.zolieapi.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.UUID;

public record DatingPhotosRequest(
        @NotNull @Size(max = 6) @Schema(description = "Uploaded media IDs (purpose dating) in display order, up to 6.") List<@NotNull UUID> mediaIds
) {
}
