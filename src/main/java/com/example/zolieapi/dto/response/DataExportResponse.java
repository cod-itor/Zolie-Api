package com.example.zolieapi.dto.response;

import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.UUID;

public record DataExportResponse(
        UUID id,
        @Schema(allowableValues = {"none", "queued", "running", "ready", "failed", "expired"}) String status,
        Instant requestedAt,
        Instant completedAt,
        Long sizeBytes,
        String downloadUrl,
        Instant expiresAt,
        Instant nextAllowedAt
) {
}
