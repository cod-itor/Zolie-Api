package com.example.zolieapi.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;
import java.util.List;

@Schema(example = "{\"year\": 2027, \"holidays\": [{\"date\": \"2027-04-14\", \"nameEn\": \"Khmer New Year\", \"nameKm\": \"បុណ្យចូលឆ្នាំខ្មែរ\"}]}")
public record TodayHolidaysRequest(
        @NotNull @Min(2000) @Max(2100) Integer year,
        @NotNull @Size(max = 60) List<@Valid Item> holidays
) {

    public record Item(
            @NotNull LocalDate date,
            @NotBlank @Size(max = 120) String nameEn,
            @Size(max = 240) String nameKm
    ) {
    }
}
