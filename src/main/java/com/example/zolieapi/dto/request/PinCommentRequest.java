package com.example.zolieapi.dto.request;

import jakarta.validation.constraints.NotNull;
import java.util.UUID;

public record PinCommentRequest(
        @NotNull UUID commentId
) {
}
