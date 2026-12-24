package com.example.zolieapi.security;

import com.example.zolieapi.config.ZolieProperties;
import com.example.zolieapi.exception.ApiException;
import com.example.zolieapi.exception.ErrorCode;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseAuthException;
import com.google.firebase.auth.FirebaseToken;
import jakarta.annotation.PostConstruct;
import java.time.Instant;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;

@Slf4j
@Component
@RequiredArgsConstructor
public class TokenVerifier {

    private static final String DEV_PREFIX = "dev:";
    private static final String DEV_ADMIN_SUFFIX = ":admin";
    private static final String DEV_EMAIL_DOMAIN = "@dev.zolie.local";

    private final ZolieProperties properties;
    private final ObjectProvider<FirebaseAuth> firebaseAuth;
    private final SessionRevocations sessionRevocations;

    @PostConstruct
    void warnAboutDevTokens() {
        if (properties.auth().devTokensEnabled() && properties.firebase().isConfigured()) {
            throw new IllegalStateException(
                    "DEV_AUTH_ENABLED must be false when Firebase is configured: dev tokens let anyone sign in as anyone.");
        }
        if (properties.auth().devTokensEnabled()) {
            log.warn("Development tokens are ENABLED (dev:<name>). Set DEV_AUTH_ENABLED=false in production.");
        }
    }

    public VerifiedToken verify(String token) {
        if (properties.auth().devTokensEnabled() && token.startsWith(DEV_PREFIX)) {
            return verifyDevToken(token.substring(DEV_PREFIX.length()));
        }
        FirebaseAuth auth = firebaseAuth.getIfAvailable();
        if (auth == null) {
            log.warn("Token rejected: Firebase is not configured and the token is not a dev token");
            throw new ApiException(ErrorCode.INVALID_TOKEN);
        }
        return verifyFirebaseToken(auth, token);
    }

    static String resolveEmail(String topLevel, java.util.Map<String, Object> claims) {
        if (topLevel != null && !topLevel.isBlank()) {
            return topLevel;
        }
        if (claims.get("firebase") instanceof java.util.Map<?, ?> firebase
                && firebase.get("identities") instanceof java.util.Map<?, ?> identities
                && identities.get("email") instanceof java.util.List<?> emails) {
            for (Object email : emails) {
                if (email instanceof String text && !text.isBlank()) {
                    return text;
                }
            }
        }
        return claims.get("email") instanceof String text && !text.isBlank() ? text : null;
    }

    private VerifiedToken verifyDevToken(String body) {
        boolean admin = body.endsWith(DEV_ADMIN_SUFFIX);
        String name = admin ? body.substring(0, body.length() - DEV_ADMIN_SUFFIX.length()) : body;
        if (!name.matches("[a-z0-9._]{3,30}")) {
            throw new ApiException(ErrorCode.INVALID_TOKEN);
        }
        return new VerifiedToken("dev-" + name, name + DEV_EMAIL_DOMAIN, admin);
    }

    private VerifiedToken verifyFirebaseToken(FirebaseAuth auth, String token) {
        try {
            FirebaseToken decoded = auth.verifyIdToken(token);
            if (decoded.getClaims().get("iat") instanceof Number issuedAt
                    && sessionRevocations.isRevoked(auth, decoded.getUid(), issuedAt.longValue())) {
                throw new ApiException(ErrorCode.INVALID_TOKEN);
            }
            boolean admin = Boolean.TRUE.equals(decoded.getClaims().get("admin"));
            Instant authTime = decoded.getClaims().get("auth_time") instanceof Number seconds
                    ? Instant.ofEpochSecond(seconds.longValue())
                    : null;
            return new VerifiedToken(decoded.getUid(), resolveEmail(decoded.getEmail(), decoded.getClaims()), admin, authTime);
        } catch (FirebaseAuthException | IllegalArgumentException e) {
            log.warn("Firebase token rejected: {} {}", e.getClass().getSimpleName(), e.getMessage());
            throw new ApiException(ErrorCode.INVALID_TOKEN);
        }
    }
}
