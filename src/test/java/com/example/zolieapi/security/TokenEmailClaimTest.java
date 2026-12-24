package com.example.zolieapi.security;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class TokenEmailClaimTest {

    @Test
    void topLevelEmailWins() {
        Map<String, Object> claims = Map.of("firebase", Map.of("identities", Map.of("email", List.of("other@x.com"))));

        assertThat(TokenVerifier.resolveEmail("me@x.com", claims)).isEqualTo("me@x.com");
    }

    @Test
    void emailIsReadFromIdentitiesWhenTheTopLevelOneIsMissing() {
        Map<String, Object> claims = Map.of("firebase", Map.of("sign_in_provider", "google.com",
                "identities", Map.of("google.com", List.of("109876543210"), "email", List.of("me@x.com"))));

        assertThat(TokenVerifier.resolveEmail(null, claims)).isEqualTo("me@x.com");
        assertThat(TokenVerifier.resolveEmail(" ", claims)).isEqualTo("me@x.com");
    }

    @Test
    void emailClaimIsTheLastFallbackAndProviderIdsAreNeverTreatedAsEmails() {
        Map<String, Object> onlyGoogleId = Map.of("firebase", Map.of("identities", Map.of("google.com", List.of("109876543210"))));

        assertThat(TokenVerifier.resolveEmail(null, onlyGoogleId)).isNull();
        assertThat(TokenVerifier.resolveEmail(null, Map.of("email", "claim@x.com"))).isEqualTo("claim@x.com");
        assertThat(TokenVerifier.resolveEmail(null, Map.of())).isNull();
    }
}
