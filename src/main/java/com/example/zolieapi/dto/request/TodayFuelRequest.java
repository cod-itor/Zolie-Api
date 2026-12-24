package com.example.zolieapi.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;

@Schema(example = "{\"petrolKhr\": 4600, \"dieselKhr\": 4400, \"effectiveFrom\": \"2027-01-01\", "
        + "\"sourceUrl\": \"https://www.commerce.gov.kh\"}")
public record TodayFuelRequest(
        @NotNull @Min(1) @Max(100000) Long petrolKhr,
        @NotNull @Min(1) @Max(100000) Long dieselKhr,
        @NotNull LocalDate effectiveFrom,
        @Size(max = 500) String sourceUrl
) {
}
