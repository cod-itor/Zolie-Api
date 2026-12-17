package com.example.zolieapi.dto.request;

import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.UUID;

public record BulkFollowRequest(
        @NotEmpty @Size(max = 30) List<@NotNull UUID> userIds
) {
}
