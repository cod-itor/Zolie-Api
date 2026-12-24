package com.example.zolieapi.service.impl;

import com.example.zolieapi.common.EmailTemplates;
import com.example.zolieapi.config.ZolieProperties;
import com.example.zolieapi.common.Enums;
import com.example.zolieapi.dto.response.CustomTokenResponse;
import com.example.zolieapi.dto.response.EmailCodeSentResponse;
import com.example.zolieapi.exception.ApiException;
import com.example.zolieapi.exception.ErrorCode;
import com.example.zolieapi.model.EmailCode;
import com.example.zolieapi.model.enums.EmailCodePurpose;
import com.example.zolieapi.model.enums.LoginMethod;
import com.example.zolieapi.model.User;
import com.example.zolieapi.repository.EmailCodeRepository;
import com.example.zolieapi.repository.UserRepository;
import com.example.zolieapi.security.AuthUser;
import com.example.zolieapi.security.RateLimiter;
import com.example.zolieapi.security.RequestOrigin;
import com.example.zolieapi.service.EmailCodeService;
import com.example.zolieapi.service.EmailService;
import com.example.zolieapi.service.IdentityService;
import com.example.zolieapi.service.LoginActivityService;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

@Slf4j
@Service
@RequiredArgsConstructor
public class EmailCodeServiceImpl implements EmailCodeService {

    private static final Duration VALID_FOR = Duration.ofMinutes(10);
    private static final Duration RESEND_AFTER = Duration.ofSeconds(60);
    private static final Duration SEND_WINDOW = Duration.ofHours(1);
    private static final Duration CHECK_WINDOW = Duration.ofMinutes(10);
    private static final int MAX_SENDS_PER_EMAIL = 5;
    private static final int MAX_SENDS_PER_IP = 60;
    private static final int MAX_CHECKS_PER_IP = 60;
    private static final int MAX_ATTEMPTS = 5;
    private static final List<EmailCodePurpose> PUBLIC_PURPOSES = List.of(EmailCodePurpose.LOGIN, EmailCodePurpose.RESET_PASSWORD);
    private static final SecureRandom RANDOM = new SecureRandom();

    private final EmailCodeRepository emailCodeRepository;
    private final EmailService emailService;
    private final IdentityService identityService;
    private final RateLimiter rateLimiter;
    private final TransactionTemplate transactionTemplate;
    private final UserRepository userRepository;
    private final ZolieProperties properties;
    private final LoginIdentifierResolver identifierResolver;
    private final LoginActivityService loginActivityService;

    @Override
    public EmailCodeSentResponse requestCode(String identifier, String rawPurpose, RequestOrigin origin) {
        EmailCodePurpose purpose = Enums.require(EmailCodePurpose.class, rawPurpose, "purpose");
        if (!PUBLIC_PURPOSES.contains(purpose)) {
            throw ApiException.invalid("purpose must be login or reset_password");
        }
        validateIdentifier(identifier);
        rateLimiter.check("email-code-send", origin.ip(), MAX_SENDS_PER_IP, SEND_WINDOW);
        Optional<String> email = identifierResolver.emailFor(identifier);
        boolean deliver = email.isPresent() && (purpose == EmailCodePurpose.LOGIN && identifierResolver.isEmail(identifier)
                || identityService.findUidByEmail(email.get()).isPresent());
        return issueAndSend(codeKey(identifier, email), purpose, deliver, origin);
    }

    @Override
    public CustomTokenResponse login(String identifier, String code, RequestOrigin origin) {
        identityService.requireAvailable();
        validateIdentifier(identifier);
        Optional<String> email = identifierResolver.emailFor(identifier);
        consume(codeKey(identifier, email), EmailCodePurpose.LOGIN, code, origin.ip());
        String address = email.orElseThrow(() -> new ApiException(ErrorCode.INVALID_CODE));
        Optional<User> profile = userRepository.findFirstByEmailIgnoreCase(address);
        String uid;
        if (profile.isPresent()) {
            uid = profile.get().getFirebaseUid();
            identityService.markEmailVerified(uid);
        } else {
            uid = identityService.findOrCreateVerifiedUser(address);
        }
        loginActivityService.recordLogin(uid, LoginMethod.EMAIL_CODE, origin);
        return new CustomTokenResponse(identityService.createCustomToken(uid));
    }

    @Override
    public void checkResetCode(String identifier, String code, RequestOrigin origin) {
        validateIdentifier(identifier);
        Optional<String> email = identifierResolver.emailFor(identifier);
        verify(codeKey(identifier, email), EmailCodePurpose.RESET_PASSWORD, code, origin.ip(), false);
    }

    @Override
    public void resetPassword(String identifier, String code, String newPassword, RequestOrigin origin) {
        identityService.requireAvailable();
        validateIdentifier(identifier);
        Optional<String> email = identifierResolver.emailFor(identifier);
        consume(codeKey(identifier, email), EmailCodePurpose.RESET_PASSWORD, code, origin.ip());
        String uid = email.flatMap(address -> userRepository.findFirstByEmailIgnoreCase(address).map(User::getFirebaseUid))
                .or(() -> email.flatMap(identityService::findUidByEmail))
                .orElseThrow(() -> new ApiException(ErrorCode.INVALID_CODE));
        identityService.setPassword(uid, newPassword);
        identityService.revokeSessions(uid);
    }

    @Override
    public EmailCodeSentResponse requestVerification(AuthUser user, RequestOrigin origin) {
        String email = verifiableEmail(user);
        rateLimiter.check("email-code-send", origin.ip(), MAX_SENDS_PER_IP, SEND_WINDOW);
        if (identityService.isEmailVerified(user.firebaseUid())) {
            throw ApiException.rule("Your email is already verified.");
        }
        return issueAndSend(email, EmailCodePurpose.VERIFY_EMAIL, true, origin);
    }

    @Override
    public void confirmVerification(AuthUser user, String code, RequestOrigin origin) {
        String email = verifiableEmail(user);
        identityService.requireAvailable();
        consume(email, EmailCodePurpose.VERIFY_EMAIL, code, origin.ip());
        identityService.markEmailVerified(user.firebaseUid());
    }

    private EmailCodeSentResponse issueAndSend(String email, EmailCodePurpose purpose, boolean deliver, RequestOrigin origin) {
        Issued issued = transactionTemplate.execute(status -> issue(email, purpose));
        if (deliver) {
            try {
                emailService.send(EmailTemplates.code(new EmailTemplates.CodeEmail(email, displayName(email), purpose,
                        issued.code(), VALID_FOR, origin.userAgent(), origin.ip(), properties.email().logoUrl())));
            } catch (RuntimeException e) {
                log.warn("Could not send a {} code: {}", Enums.value(purpose), e.getMessage());
                emailCodeRepository.deleteById(issued.id());
                throw new ApiException(ErrorCode.EMAIL_UNAVAILABLE);
            }
        }
        return new EmailCodeSentResponse(VALID_FOR.toSeconds(), RESEND_AFTER.toSeconds());
    }

    private Issued issue(String email, EmailCodePurpose purpose) {
        emailCodeRepository.lock(lockKey(email, purpose));
        Instant now = Instant.now();
        emailCodeRepository.findFirstByEmailAndPurposeOrderByCreatedAtDesc(email, purpose).ifPresent(latest -> {
            Instant allowedAt = latest.getCreatedAt().plus(RESEND_AFTER);
            if (now.isBefore(allowedAt)) {
                throw rateLimited(Duration.between(now, allowedAt));
            }
        });
        if (emailCodeRepository.countByEmailAndPurposeAndCreatedAtAfter(email, purpose, now.minus(SEND_WINDOW)) >= MAX_SENDS_PER_EMAIL) {
            throw rateLimited(SEND_WINDOW);
        }
        emailCodeRepository.consumeActive(email, purpose, now);
        UUID id = UUID.randomUUID();
        String code = "%06d".formatted(RANDOM.nextInt(1_000_000));
        emailCodeRepository.save(EmailCode.builder()
                .id(id)
                .email(email)
                .purpose(purpose)
                .codeHash(hash(id, code))
                .attempts((short) 0)
                .expiresAt(now.plus(VALID_FOR))
                .createdAt(now)
                .build());
        return new Issued(id, code);
    }

    private void consume(String email, EmailCodePurpose purpose, String code, String clientIp) {
        verify(email, purpose, code, clientIp, true);
    }

    /**
     * Checks a code. A wrong guess always counts toward the attempt limit; only a {@code markUsed} check
     * consumes a right code, so the reset flow can confirm the code first and use it when the password is set.
     */
    private void verify(String email, EmailCodePurpose purpose, String code, String clientIp, boolean markUsed) {
        rateLimiter.check("email-code-check", clientIp, MAX_CHECKS_PER_IP, CHECK_WINDOW);
        Check check = transactionTemplate.execute(status -> check(email, purpose, code, markUsed));
        switch (check.result()) {
            case ACCEPTED -> {
            }
            case EXPIRED -> throw new ApiException(ErrorCode.CODE_EXPIRED);
            case LOCKED -> throw new ApiException(ErrorCode.TOO_MANY_ATTEMPTS);
            case MISSING -> throw new ApiException(ErrorCode.INVALID_CODE, "This code is not right. Ask for a new one.");
            case WRONG -> throw new ApiException(ErrorCode.INVALID_CODE, check.remaining() == 1
                    ? "This code is not right. You have 1 try left."
                    : "This code is not right. You have " + check.remaining() + " tries left.");
        }
    }

    private Check check(String email, EmailCodePurpose purpose, String code, boolean markUsed) {
        emailCodeRepository.lock(lockKey(email, purpose));
        EmailCode active = emailCodeRepository
                .findFirstByEmailAndPurposeAndConsumedAtIsNullOrderByCreatedAtDesc(email, purpose)
                .orElse(null);
        Instant now = Instant.now();
        if (active == null) {
            return new Check(Result.MISSING, 0);
        }
        if (!now.isBefore(active.getExpiresAt())) {
            return new Check(Result.EXPIRED, 0);
        }
        if (active.getAttempts() >= MAX_ATTEMPTS) {
            return new Check(Result.LOCKED, 0);
        }
        if (matches(active, code)) {
            if (markUsed) {
                active.setConsumedAt(now);
            }
            return new Check(Result.ACCEPTED, 0);
        }
        int attempts = active.getAttempts() + 1;
        active.setAttempts((short) attempts);
        return attempts >= MAX_ATTEMPTS ? new Check(Result.LOCKED, 0) : new Check(Result.WRONG, MAX_ATTEMPTS - attempts);
    }

    private boolean matches(EmailCode active, String code) {
        byte[] expected = active.getCodeHash().getBytes(StandardCharsets.US_ASCII);
        byte[] actual = hash(active.getId(), code).getBytes(StandardCharsets.US_ASCII);
        return MessageDigest.isEqual(expected, actual);
    }

    private String displayName(String email) {
        return userRepository.findFirstByEmailIgnoreCase(email).map(User::getDisplayName).orElse(null);
    }

    private String verifiableEmail(AuthUser user) {
        String email = user.email() == null ? "" : normalize(user.email());
        if (email.isEmpty() || identifierResolver.isInternal(email)) {
            throw ApiException.rule("This account has no email address to verify.");
        }
        return email;
    }

    private String codeKey(String identifier, Optional<String> email) {
        return email.orElseGet(() -> "unknown:" + identifierResolver.normalize(identifier));
    }

    private void validateIdentifier(String identifier) {
        String normalized = identifierResolver.normalize(identifier);
        boolean email = normalized.contains("@");
        if (email ? !normalized.matches("[^@\\s]+@[^@\\s]+\\.[^@\\s]+") : !normalized.matches("[a-z0-9._]{3,30}")) {
            throw ApiException.invalid("identifier must be an email address or a username");
        }
    }

    private static String normalize(String email) {
        return email.trim().toLowerCase(Locale.ROOT);
    }

    private static String lockKey(String email, EmailCodePurpose purpose) {
        return "email-code:" + Enums.value(purpose) + ":" + email;
    }

    private static ApiException rateLimited(Duration wait) {
        return new ApiException(ErrorCode.RATE_LIMITED, "Wait a moment before asking for a new code.",
                Math.max(1, wait.toSeconds()));
    }

    private static String hash(UUID id, String code) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest((id + ":" + code).getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private enum Result {
        ACCEPTED,
        WRONG,
        EXPIRED,
        LOCKED,
        MISSING
    }

    private record Check(Result result, int remaining) {
    }

    private record Issued(UUID id, String code) {
    }
}
