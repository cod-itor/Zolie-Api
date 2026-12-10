package com.example.zolieapi.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

@Schema(example = "{\"displayName\": \"Sreypich Kim\", \"khmerName\": \"ស្រីពេជ្រ\", \"bio\": \"Film photos, weekends in Kampot\", \"city\": \"Phnom Penh\"}")
public record UpdateProfileRequest(
        String username,
        @Size(max = 200) String displayName,
        @Size(max = 200) String khmerName,
        @Size(max = 1200) String bio,
        @Size(max = 200) String websiteUrl,
        @Size(max = 80) String city,
        UUID avatarMediaId,
        UUID coverMediaId,
        @Size(max = 6) @Schema(description = "Replaces Places I love (up to 6).") List<@NotNull UUID> favoritePlaceIds,
        @Schema(description = "Not accepted. The date of birth is locked after sign-up.") LocalDate dateOfBirth
) {
}
