package com.example.zolieapi.service.impl;

import com.example.zolieapi.config.ZolieProperties;
import com.example.zolieapi.exception.ApiException;
import com.example.zolieapi.exception.ErrorCode;
import com.example.zolieapi.security.SessionRevocations;
import com.example.zolieapi.service.IdentityService;
import com.google.firebase.auth.AuthErrorCode;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseAuthException;
import com.google.firebase.auth.UserRecord;
import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

@Slf4j
@Service
@RequiredArgsConstructor
public class FirebaseIdentityServiceImpl implements IdentityService {

    private static final String PASSWORD_CHECK_URL = "https://identitytoolkit.googleapis.com/v1/accounts:signInWithPassword?key=";
    private static final Duration TIMEOUT = Duration.ofSeconds(10);
    private static final Set<String> WRONG_CREDENTIALS = Set.of(
            "INVALID_LOGIN_CREDENTIALS", "EMAIL_NOT_FOUND", "INVALID_PASSWORD", "USER_DISABLED", "INVALID_EMAIL");

    private final ObjectProvider<FirebaseAuth> firebaseAuth;
    private final ZolieProperties properties;
    private final SessionRevocations sessionRevocations;
    private final HttpClient httpClient = HttpClient.newBuilder().connectTimeout(TIMEOUT).build();
    private final JsonMapper jsonMapper = JsonMapper.builder().build();

    @Override
    public void requireAvailable() {
        auth();
    }

    @Override
    public Optional<String> findUidByEmail(String email) {
        try {
            return Optional.of(auth().getUserByEmail(email).getUid());
        } catch (FirebaseAuthException e) {
            if (e.getAuthErrorCode() == AuthErrorCode.USER_NOT_FOUND) {
                return Optional.empty();
            }
            throw failure("look up a user", e);
        }
    }

    @Override
    public java.util.List<String> signInMethods(String email) {
        try {
            var providers = auth().getUserByEmail(email).getProviderData();
            return providers == null ? java.util.List.of() : java.util.Arrays.stream(providers)
                    .map(provider -> provider.getProviderId())
                    .filter(id -> !"firebase".equals(id) && !"phone".equals(id))
                    .distinct().toList();
        } catch (FirebaseAuthException | RuntimeException e) {
            return java.util.List.of();
        }
    }

    @Override
    public Optional<String> verifyPassword(String email, String password) {
        requireAvailable();
        String apiKey = properties.firebase().webApiKey();
        if (apiKey == null || apiKey.isBlank()) {
            log.warn("Password login needs FIREBASE_WEB_API_KEY");
            throw new ApiException(ErrorCode.LOGIN_UNAVAILABLE);
        }
        String body = jsonMapper.writeValueAsString(Map.of("email", email, "password", password, "returnSecureToken", false));
        HttpRequest request = HttpRequest.newBuilder(URI.create(PASSWORD_CHECK_URL + URLEncoder.encode(apiKey, StandardCharsets.UTF_8)))
                .timeout(TIMEOUT)
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body))
                .build();
        try {
            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
            JsonNode json = jsonMapper.readTree(response.body());
            if (response.statusCode() == 200) {
                return Optional.of(json.path("localId").asString());
            }
            String message = json.path("error").path("message").asString("");
            String reason = message.contains(":") ? message.substring(0, message.indexOf(':')).trim() : message.trim();
            if (WRONG_CREDENTIALS.contains(reason)) {
                return Optional.empty();
            }
            if (reason.startsWith("TOO_MANY_ATTEMPTS")) {
                throw new ApiException(ErrorCode.RATE_LIMITED, "Too many tries. Wait a few minutes and try again.", 300L);
            }
            log.warn("Firebase refused a password check: HTTP {} {}", response.statusCode(), reason);
            throw new ApiException(ErrorCode.LOGIN_UNAVAILABLE);
        } catch (IOException e) {
            log.warn("Firebase password check failed: {}", e.getMessage());
            throw new ApiException(ErrorCode.LOGIN_UNAVAILABLE);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new ApiException(ErrorCode.LOGIN_UNAVAILABLE);
        }
    }

    @Override
    public String findOrCreateVerifiedUser(String email) {
        Optional<String> existing = findUidByEmail(email);
        if (existing.isPresent()) {
            markEmailVerified(existing.get());
            return existing.get();
        }
        try {
            return auth().createUser(new UserRecord.CreateRequest().setEmail(email).setEmailVerified(true)).getUid();
        } catch (FirebaseAuthException e) {
            if (e.getAuthErrorCode() == AuthErrorCode.EMAIL_ALREADY_EXISTS) {
                return findUidByEmail(email).orElseThrow(() -> failure("create a user", e));
            }
            throw failure("create a user", e);
        }
    }

    @Override
    public String createCustomToken(String uid) {
        try {
            return auth().createCustomToken(uid);
        } catch (FirebaseAuthException e) {
            throw failure("create a login token", e);
        }
    }

    @Override
    public void setPassword(String uid, String password) {
        try {
            auth().updateUser(new UserRecord.UpdateRequest(uid).setPassword(password).setEmailVerified(true));
        } catch (FirebaseAuthException e) {
            throw failure("set a password", e);
        }
    }

    @Override
    public boolean isEmailVerified(String uid) {
        try {
            return auth().getUser(uid).isEmailVerified();
        } catch (FirebaseAuthException e) {
            throw failure("read a user", e);
        }
    }

    @Override
    public void markEmailVerified(String uid) {
        try {
            auth().updateUser(new UserRecord.UpdateRequest(uid).setEmailVerified(true));
        } catch (FirebaseAuthException e) {
            throw failure("verify an email", e);
        }
    }

    @Override
    public void revokeSessions(String uid) {
        try {
            auth().revokeRefreshTokens(uid);
            sessionRevocations.forget(uid);
        } catch (FirebaseAuthException e) {
            throw failure("sign out other devices", e);
        }
    }

    private FirebaseAuth auth() {
        FirebaseAuth auth = firebaseAuth.getIfAvailable();
        if (auth == null) {
            throw new ApiException(ErrorCode.LOGIN_UNAVAILABLE);
        }
        return auth;
    }

    private ApiException failure(String action, FirebaseAuthException e) {
        log.warn("Firebase could not {}: {} {}", action, e.getAuthErrorCode(), e.getMessage());
        return new ApiException(ErrorCode.LOGIN_UNAVAILABLE);
    }
}
