package com.example.zolieapi.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.UUID;

@Schema(example = "{\"title\": \"Boat races (new time)\", \"startsAt\": \"2027-11-24T08:00:00Z\"}")
public record UpdateEventRequest(
        @Size(max = 120) String title,
        @Size(max = 2000) String description,
        @Schema(allowableValues = {"festival", "music", "food", "sports", "market", "community", "other"}) String category,
        UUID coverMediaId,
        Instant startsAt,
        Instant endsAt,
        UUID placeId,
        @Size(max = 120) String venueName,
        Boolean isFree,
        @Size(max = 80) String priceNote,
        String visibility,
        Boolean showGuestList
) {
}
