package com.example.zolieapi.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;

@Schema(example = "{\"code\": \"123456\"}")
public record EmailCodeConfirmRequest(
        @NotBlank @Pattern(regexp = "\\d{6}") String code
) {
}
