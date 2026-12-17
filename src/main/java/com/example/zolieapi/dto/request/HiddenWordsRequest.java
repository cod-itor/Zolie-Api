package com.example.zolieapi.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;

@Schema(example = "{\"words\": [\"spam\", \"🍆\"], \"hideOffensive\": true}")
public record HiddenWordsRequest(
        @Schema(description = "Replaces the whole list. Up to 100 words, phrases or emojis of at most 50 characters")
        @Size(max = 100) List<@NotNull @Size(max = 200) String> words,
        @Schema(description = "Also hide comments and message requests with common offensive words")
        Boolean hideOffensive
) {
}
