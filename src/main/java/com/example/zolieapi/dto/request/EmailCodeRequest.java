package com.example.zolieapi.dto.request;

import com.fasterxml.jackson.annotation.JsonAlias;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

@Schema(example = "{\"identifier\": \"dara.sok\", \"purpose\": \"login\"}")
public record EmailCodeRequest(
        @NotBlank @Size(max = 320) @JsonAlias("email") String identifier,
        @NotBlank @Schema(allowableValues = {"login", "reset_password"}) String purpose
) {
}
