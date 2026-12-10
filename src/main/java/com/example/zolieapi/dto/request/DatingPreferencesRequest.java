package com.example.zolieapi.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;

@Schema(example = "{\"genders\": [\"woman\", \"man\"], \"minAge\": 22, \"maxAge\": 30, \"maxDistanceKm\": 10}")
public record DatingPreferencesRequest(
        @Size(max = 4) @Schema(allowableValues = {"woman", "man", "nonbinary", "other"}, example = "[\"woman\", \"man\"]") List<@NotNull String> genders,
        @Schema(example = "18") Integer minAge,
        @Schema(example = "35") Integer maxAge,
        @Schema(example = "25") Integer maxDistanceKm
) {
}
