package com.example.zolieapi.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.UUID;

@Schema(example = "{\"conversationIds\": [\"00000000-0000-0000-0000-000000000000\"]}")
public record ForwardMessageRequest(
        @NotEmpty @Size(max = 5) List<@NotNull UUID> conversationIds
) {
}
