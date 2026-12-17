package com.example.zolieapi.dto.response;

import io.swagger.v3.oas.annotations.media.Schema;

public record AvailabilityResponse(
        String username,
        boolean available,
        @Schema(allowableValues = {"invalid", "reserved", "taken"}) String reason
) {
}
