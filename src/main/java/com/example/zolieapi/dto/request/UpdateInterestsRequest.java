package com.example.zolieapi.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;

public record UpdateInterestsRequest(
        @NotNull @Size(max = 30) @Schema(example = "[1, 2, 3]") List<@NotNull Integer> interestIds
) {
}
