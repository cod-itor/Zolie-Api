package com.example.zolieapi.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(example = "{\"posts\": true, \"stories\": true, \"notes\": false}")
public record MuteRequest(
        Boolean posts,
        Boolean stories,
        Boolean notes
) {
}
