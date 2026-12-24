package com.example.zolieapi.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.List;

@Schema(example = "{\"level\": \"warning\", \"titleEn\": \"Flood warning along the Mekong\", \"titleKm\": \"ការព្រមានទឹកជំនន់\", "
        + "\"provinceCodes\": [\"KCM\", \"KT\"], \"sourceName\": \"MOWRAM\", \"expiresAt\": \"2027-01-05T00:00:00Z\"}")
public record TodayAlertRequest(
        @NotBlank @Schema(allowableValues = {"info", "watch", "warning", "emergency"}) String level,
        @NotBlank @Size(max = 200) String titleEn,
        @Size(max = 400) String titleKm,
        @Size(max = 2000) String bodyEn,
        @Size(max = 4000) String bodyKm,
        @Size(max = 25) List<@NotBlank @Size(max = 4) String> provinceCodes,
        @NotBlank @Size(max = 100) String sourceName,
        @Size(max = 500) String sourceUrl,
        Instant startsAt,
        @NotNull Instant expiresAt
) {
}
