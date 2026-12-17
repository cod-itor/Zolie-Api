package com.example.zolieapi.dto.request;

import com.fasterxml.jackson.annotation.JsonAlias;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

@Schema(example = "{\"identifier\": \"dara.sok\", \"code\": \"123456\", \"newPassword\": \"a-new-password\"}")
public record PasswordResetRequest(
        @NotBlank @Size(max = 320) @JsonAlias("email") String identifier,
        @NotBlank @Pattern(regexp = "\\d{6}") String code,
        @NotBlank @Size(min = 8, max = 128) String newPassword
) {
}
