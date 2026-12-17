package com.example.zolieapi.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;
import java.util.UUID;

@Schema(example = "{\"posts\": [\"00000000-0000-0000-0000-000000000000\"], \"reels\": []}")
public record WatchRequest(
        List<UUID> posts,
        List<UUID> reels
) {
}
