package com.example.zolieapi.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Schema(example = "{\"type\": \"text\", \"caption\": \"Sunset in Kampot #KampotWeekend\", \"visibility\": \"public\"}")
public record CreatePostRequest(
        @NotBlank @Schema(allowableValues = {"text", "photo", "carousel", "video", "poll", "audio"}) String type,
        @Schema(example = "Sunset in Kampot #KampotWeekend") @Size(max = 9000) String caption,
        @Size(max = 10) List<@NotNull UUID> mediaIds,
        @Valid PollRequest poll,
        @Size(max = 20) List<@NotNull UUID> taggedUserIds,
        @Schema(allowableValues = {"public", "followers", "close_friends", "private"}) String visibility,
        UUID placeId,
        UUID soundId,
        @Size(max = 20) String textBackground,
        @Size(max = 20) String textStyle,
        Boolean commentsEnabled,
        @Schema(description = "Alt text per media item, keyed by mediaId (at most 300 characters each)")
        @Size(max = 10) Map<@NotNull UUID, @Size(max = 1200) String> altTexts
) {
}
