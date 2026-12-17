package com.example.zolieapi.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

@Schema(example = "{\"text\": \"See you at 7 instead\"}")
public record EditMessageRequest(
        @NotBlank @Size(max = 2000) String text
) {
}
