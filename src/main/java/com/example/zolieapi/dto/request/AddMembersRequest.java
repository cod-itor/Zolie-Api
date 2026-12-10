package com.example.zolieapi.dto.request;

import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.UUID;

public record AddMembersRequest(
        @NotEmpty @Size(max = 49) List<@NotNull UUID> userIds
) {
}
