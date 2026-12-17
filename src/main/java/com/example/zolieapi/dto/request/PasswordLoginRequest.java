package com.example.zolieapi.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

@Schema(example = "{\"identifier\": \"dara.sok\", \"password\": \"my-password\"}")
public record PasswordLoginRequest(
        @NotBlank @Size(max = 320) String identifier,
        @NotBlank @Size(max = 128) String password
) {
}
