package com.example.zolieapi.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.List;

public record PollRequest(
        @NotEmpty @Size(max = 4) @Schema(example = "[\"Amok\", \"Lok lak\"]") List<@NotNull String> options,
        Instant endsAt,
        Boolean allowMultiple,
        Boolean showResultsBeforeVoting
) {
}
