package com.example.zolieapi.dto.response;

import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.UUID;

public record LoginEventResponse(
        UUID id,
        @Schema(allowableValues = {"password", "email_code", "device"}) String method,
        @Schema(example = "Chrome on Mac") String deviceName,
        @Schema(allowableValues = {"android", "ios", "web", "unknown"}) String platform,
        @Schema(example = "IP 203.144.•.•") String network,
        boolean newDevice,
        boolean disowned,
        Instant createdAt,
        @Schema(description = "True for the sign-in of the session that made this request") boolean current
) {
}
