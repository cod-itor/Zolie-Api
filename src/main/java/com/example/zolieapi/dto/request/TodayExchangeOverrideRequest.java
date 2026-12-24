package com.example.zolieapi.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;

@Schema(example = "{\"rates\": [{\"currency\": \"USD\", \"khr\": 4100}], \"note\": \"NBC page is down\", \"validHours\": 24}")
public record TodayExchangeOverrideRequest(
        @NotNull @Size(min = 1, max = 30) List<@Valid Rate> rates,
        @Size(max = 200) String note,
        @Min(1) @Max(168) Integer validHours
) {

    public record Rate(
            @NotBlank @Size(min = 3, max = 3) String currency,
            @NotNull @DecimalMin("0.0001") Double khr
    ) {
    }
}
