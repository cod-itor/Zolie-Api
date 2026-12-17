package com.example.zolieapi.service.impl;

import com.example.zolieapi.dto.response.CustomTokenResponse;
import com.example.zolieapi.exception.ApiException;
import com.example.zolieapi.exception.ErrorCode;
import com.example.zolieapi.model.enums.LoginMethod;
import com.example.zolieapi.security.RateLimiter;
import com.example.zolieapi.security.RequestOrigin;
import com.example.zolieapi.service.IdentityService;
import com.example.zolieapi.service.LoginActivityService;
import com.example.zolieapi.service.LoginService;
import java.time.Duration;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class LoginServiceImpl implements LoginService {

    private static final int MAX_TRIES_PER_IP = 60;
    private static final int MAX_TRIES_PER_ACCOUNT = 10;
    private static final Duration WINDOW = Duration.ofMinutes(15);

    private final IdentityService identityService;
    private final LoginIdentifierResolver identifierResolver;
    private final RateLimiter rateLimiter;
    private final LoginActivityService loginActivityService;

    @Override
    public CustomTokenResponse passwordLogin(String identifier, String password, RequestOrigin origin) {
        identityService.requireAvailable();
        rateLimiter.check("password-login-ip", origin.ip(), MAX_TRIES_PER_IP, WINDOW);
        String account = identifierResolver.normalize(identifier);
        rateLimiter.check("password-login-account", account, MAX_TRIES_PER_ACCOUNT, WINDOW);
        String email = identifierResolver.emailFor(identifier)
                .orElseThrow(() -> new ApiException(ErrorCode.INVALID_CREDENTIALS));
        String uid = identityService.verifyPassword(email, password)
                .orElseThrow(() -> new ApiException(ErrorCode.INVALID_CREDENTIALS));
        rateLimiter.reset("password-login-account", account);
        loginActivityService.recordLogin(uid, LoginMethod.PASSWORD, origin);
        return new CustomTokenResponse(identityService.createCustomToken(uid));
    }
}
