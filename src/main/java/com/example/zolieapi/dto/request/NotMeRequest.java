package com.example.zolieapi.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record NotMeRequest(
        @NotBlank @Size(max = 100) String token
) {
}
