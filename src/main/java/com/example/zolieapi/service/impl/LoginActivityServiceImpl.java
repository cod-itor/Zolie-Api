package com.example.zolieapi.service.impl;

import com.example.zolieapi.common.Cursor;
import com.example.zolieapi.common.CursorPage;
import com.example.zolieapi.common.Devices;
import com.example.zolieapi.common.EmailTemplates;
import com.example.zolieapi.common.Enums;
import com.example.zolieapi.common.Texts;
import com.example.zolieapi.config.ZolieProperties;
import com.example.zolieapi.dto.response.LoginEventResponse;
import com.example.zolieapi.dto.response.NotMeResponse;
import com.example.zolieapi.exception.ApiException;
import com.example.zolieapi.exception.ErrorCode;
import com.example.zolieapi.model.LoginEvent;
import com.example.zolieapi.model.User;
import com.example.zolieapi.model.enums.LoginMethod;
import com.example.zolieapi.model.enums.NotificationTarget;
import com.example.zolieapi.model.enums.NotificationType;
import com.example.zolieapi.repository.DeviceTokenRepository;
import com.example.zolieapi.repository.LoginEventRepository;
import com.example.zolieapi.repository.UserRepository;
import com.example.zolieapi.security.RateLimiter;
import com.example.zolieapi.security.RequestOrigin;
import com.example.zolieapi.service.AccountService;
import com.example.zolieapi.service.EmailService;
import com.example.zolieapi.service.IdempotencyService;
import com.example.zolieapi.service.LoginActivityService;
import com.example.zolieapi.service.NotificationService;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

@Slf4j
@Service
@RequiredArgsConstructor
public class LoginActivityServiceImpl implements LoginActivityService {

    private static final Duration SAME_SIGN_IN = Duration.ofMinutes(15);
    private static final Duration SIGN_IN_MATCH = Duration.ofMinutes(10);
    private static final Duration LINK_VALID_FOR = Duration.ofDays(7);
    private static final Duration ALERT_WINDOW = Duration.ofHours(1);
    private static final int MAX_ALERTS_PER_WINDOW = 3;
    private static final int MAX_LINK_TRIES_PER_IP = 20;
    private static final int MAX_DEVICE_NAME = 100;
    private static final String RESET_HINT = "We logged you out on every device. Reset your password now to keep your account safe.";
    private static final SecureRandom RANDOM = new SecureRandom();

    private final LoginEventRepository loginEventRepository;
    private final UserRepository userRepository;
    private final DeviceTokenRepository deviceTokenRepository;
    private final NotificationService notificationService;
    private final EmailService emailService;
    private final AccountService accountService;
    private final IdempotencyService idempotencyService;
    private final RateLimiter rateLimiter;
    private final TransactionTemplate transactionTemplate;
    private final LoginIdentifierResolver identifierResolver;
    private final ZolieProperties properties;

    @Override
    public void recordLogin(String firebaseUid, LoginMethod method, RequestOrigin origin) {
        try {
            userRepository.findByFirebaseUid(firebaseUid)
                    .ifPresent(user -> record(user.getId(), method, Devices.label(origin.userAgent()), origin));
        } catch (RuntimeException e) {
            log.warn("Could not record a sign-in: {}", e.getMessage());
        }
    }

    @Override
    public void recordDevice(UUID userId, String deviceName, RequestOrigin origin) {
        String cleaned = Texts.clean(deviceName);
        String label = cleaned == null ? Devices.label(origin.userAgent())
                : cleaned.substring(0, Math.min(cleaned.length(), MAX_DEVICE_NAME));
        try {
            record(userId, LoginMethod.DEVICE, label, origin);
        } catch (RuntimeException e) {
            log.warn("Could not record a new device: user={} {}", userId, e.getMessage());
        }
    }

    @Override
    @Transactional(readOnly = true)
    public CursorPage<LoginEventResponse> list(UUID userId, Instant authTime, RequestOrigin origin, String cursor,
                                               Integer limit) {
        int size = CursorPage.limit(limit);
        Cursor from = Cursor.decode(cursor);
        UUID currentId = currentEventId(userId, authTime, origin);
        return CursorPage.of(loginEventRepository.findPage(userId, from.time(), from.id(), size + 1), size,
                event -> new Cursor(event.getCreatedAt(), event.getId()),
                page -> page.stream().map(event -> toResponse(event, event.getId().equals(currentId))).toList());
    }

    private UUID currentEventId(UUID userId, Instant authTime, RequestOrigin origin) {
        if (authTime != null) {
            Optional<LoginEvent> signIn = loginEventRepository.findSignInNear(userId, authTime,
                    authTime.minus(SIGN_IN_MATCH), authTime.plus(SIGN_IN_MATCH));
            if (signIn.isPresent()) {
                return signIn.get().getId();
            }
        }
        String platform = Devices.platform(origin.userAgent());
        String network = Devices.network(origin.ip());
        String deviceKey = hash(platform + "|" + Devices.label(origin.userAgent()).toLowerCase(Locale.ROOT));
        return loginEventRepository
                .findFirstByUserIdAndDeviceKeyAndNetworkAndDisownedAtIsNullOrderByCreatedAtDesc(userId, deviceKey, network)
                .or(() -> loginEventRepository.findFirstByUserIdAndDeviceKeyAndDisownedAtIsNullOrderByCreatedAtDesc(
                        userId, deviceKey))
                .or(() -> loginEventRepository
                        .findFirstByUserIdAndMethodAndPlatformAndNetworkAndDisownedAtIsNullOrderByCreatedAtDesc(
                                userId, LoginMethod.DEVICE, platform, network))
                .map(LoginEvent::getId)
                .orElse(null);
    }

    @Override
    @Transactional
    public NotMeResponse notMe(UUID userId, UUID eventId) {
        LoginEvent event = loginEventRepository.findById(eventId)
                .filter(found -> found.getUserId().equals(userId))
                .orElseThrow(ApiException::notFound);
        return disown(event);
    }

    @Override
    @Transactional
    public NotMeResponse notMeByLink(String token, RequestOrigin origin) {
        rateLimiter.check("not-me-link", origin.ip(), MAX_LINK_TRIES_PER_IP, ALERT_WINDOW);
        LoginEvent event = loginEventRepository.findByNotMeTokenHash(hash(token.trim()))
                .filter(found -> found.getCreatedAt().isAfter(Instant.now().minus(LINK_VALID_FOR)))
                .orElseThrow(() -> new ApiException(ErrorCode.INVALID_CODE, "This link is not valid or has expired."));
        return disown(event);
    }

    private NotMeResponse disown(LoginEvent event) {
        if (event.getDisownedAt() == null) {
            event.setDisownedAt(Instant.now());
            loginEventRepository.saveAndFlush(event);
        }
        deviceTokenRepository.deleteAllOfUser(event.getUserId());
        accountService.revokeOtherSessions(event.getUserId());
        log.info("Sign-in reported as not the owner, sessions revoked: user={} event={}", event.getUserId(), event.getId());
        return new NotMeResponse(true, true, RESET_HINT);
    }

    private void record(UUID userId, LoginMethod method, String label, RequestOrigin origin) {
        Alert alert = transactionTemplate.execute(status -> save(userId, method, label, origin));
        if (alert != null) {
            sendEmail(alert);
        }
    }

    private Alert save(UUID userId, LoginMethod method, String label, RequestOrigin origin) {
        idempotencyService.lock("login-event:" + userId);
        Instant now = Instant.now();
        String platform = Devices.platform(origin.userAgent());
        if (method == LoginMethod.DEVICE && Devices.UNKNOWN.equals(platform)) {
            platform = Devices.ANDROID;
        }
        String network = Devices.network(origin.ip());
        String deviceKey = hash(platform + "|" + label.toLowerCase(Locale.ROOT));
        boolean firstEver = !loginEventRepository.existsByUserId(userId);
        boolean newDevice = !firstEver && !loginEventRepository.existsByUserIdAndDeviceKey(userId, deviceKey);
        boolean sameSignIn = loginEventRepository.existsByUserIdAndPlatformAndNetworkAndCreatedAtAfter(userId, platform,
                network, now.minus(SAME_SIGN_IN));
        boolean alert = newDevice && !sameSignIn
                && rateLimiter.tryAcquire("login-alert", userId, MAX_ALERTS_PER_WINDOW, ALERT_WINDOW);
        String token = alert ? newToken() : null;
        LoginEvent event = loginEventRepository.saveAndFlush(LoginEvent.builder()
                .userId(userId)
                .method(method)
                .deviceKey(deviceKey)
                .deviceName(label)
                .platform(platform)
                .network(network)
                .newDevice(newDevice)
                .alerted(alert)
                .notMeTokenHash(token == null ? null : hash(token))
                .build());
        if (!alert) {
            return null;
        }
        notificationService.send(userId, null, NotificationType.LOGIN_ALERT, NotificationTarget.LOGIN, event.getId());
        User user = userRepository.findById(userId).orElseThrow(ApiException::notFound);
        return new Alert(user.getEmail(), user.getDisplayName(), label, network, now, token);
    }

    private void sendEmail(Alert alert) {
        if (alert.email() == null || identifierResolver.isInternal(alert.email())) {
            return;
        }
        try {
            emailService.send(EmailTemplates.loginAlert(new EmailTemplates.LoginAlertEmail(alert.email(), alert.name(),
                    alert.device(), alert.network(), alert.at(), notMeUrl(alert.token()), properties.email().logoUrl())));
        } catch (RuntimeException e) {
            log.warn("Could not send a new-login email: {}", e.getMessage());
        }
    }

    private String notMeUrl(String token) {
        String webUrl = properties.email().webUrl();
        if (webUrl == null || webUrl.isBlank()) {
            return null;
        }
        return webUrl.replaceAll("/+$", "") + "/not-me?token=" + token;
    }

    private LoginEventResponse toResponse(LoginEvent event, boolean current) {
        return new LoginEventResponse(event.getId(), Enums.value(event.getMethod()), event.getDeviceName(),
                event.getPlatform(), event.getNetwork(), event.isNewDevice(), event.getDisownedAt() != null,
                event.getCreatedAt(), current);
    }

    private static String newToken() {
        byte[] bytes = new byte[32];
        RANDOM.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    private static String hash(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private record Alert(String email, String name, String device, String network, Instant at, String token) {
    }
}
