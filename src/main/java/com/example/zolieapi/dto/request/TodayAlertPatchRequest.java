package com.example.zolieapi.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.List;

@Schema(example = "{\"level\": \"emergency\", \"expiresAt\": \"2027-01-06T00:00:00Z\"}")
public record TodayAlertPatchRequest(
        @Schema(allowableValues = {"info", "watch", "warning", "emergency"}) String level,
        @Size(max = 200) String titleEn,
        @Size(max = 400) String titleKm,
        @Size(max = 2000) String bodyEn,
        @Size(max = 4000) String bodyKm,
        @Size(max = 25) List<@Size(max = 4) String> provinceCodes,
        @Size(max = 100) String sourceName,
        @Size(max = 500) String sourceUrl,
        Instant startsAt,
        Instant expiresAt
) {
}
