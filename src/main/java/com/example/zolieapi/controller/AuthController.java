package com.example.zolieapi.controller;

import com.example.zolieapi.dto.request.EmailCodeLoginRequest;
import com.example.zolieapi.dto.request.EmailCodeRequest;
import com.example.zolieapi.dto.request.NotMeRequest;
import com.example.zolieapi.dto.response.NotMeResponse;
import com.example.zolieapi.service.LoginActivityService;
import com.example.zolieapi.dto.request.PasswordLoginRequest;
import com.example.zolieapi.dto.request.PasswordResetRequest;
import com.example.zolieapi.dto.response.AvailabilityResponse;
import com.example.zolieapi.dto.response.CustomTokenResponse;
import com.example.zolieapi.dto.response.EmailCodeSentResponse;
import com.example.zolieapi.security.RequestOrigin;
import com.example.zolieapi.service.AccountService;
import com.example.zolieapi.service.EmailCodeService;
import com.example.zolieapi.service.LoginService;
import io.swagger.v3.oas.annotations.security.SecurityRequirements;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequiredArgsConstructor
@SecurityRequirements
public class AuthController {

    private final AccountService accountService;
    private final EmailCodeService emailCodeService;
    private final LoginService loginService;
    private final LoginActivityService loginActivityService;

    @GetMapping("/usernames/{username}/availability")
    public AvailabilityResponse checkUsername(@PathVariable String username, HttpServletRequest request) {
        return accountService.checkUsername(username, request.getRemoteAddr());
    }

    @PostMapping("/auth/password-login")
    public CustomTokenResponse loginWithPassword(@Valid @RequestBody PasswordLoginRequest body, HttpServletRequest request) {
        return loginService.passwordLogin(body.identifier(), body.password(), RequestOrigin.of(request));
    }

    @PostMapping("/auth/email-codes")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public EmailCodeSentResponse sendEmailCode(@Valid @RequestBody EmailCodeRequest body, HttpServletRequest request) {
        return emailCodeService.requestCode(body.identifier(), body.purpose(), RequestOrigin.of(request));
    }

    @PostMapping("/auth/email-codes/login")
    public CustomTokenResponse loginWithEmailCode(@Valid @RequestBody EmailCodeLoginRequest body, HttpServletRequest request) {
        return emailCodeService.login(body.identifier(), body.code(), RequestOrigin.of(request));
    }

    @PostMapping("/auth/not-me")
    public NotMeResponse reportLoginFromEmail(@Valid @RequestBody NotMeRequest body, HttpServletRequest request) {
        return loginActivityService.notMeByLink(body.token(), RequestOrigin.of(request));
    }

    @PostMapping("/auth/password-reset/check")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void checkResetCode(@Valid @RequestBody EmailCodeLoginRequest body, HttpServletRequest request) {
        emailCodeService.checkResetCode(body.identifier(), body.code(), RequestOrigin.of(request));
    }

    @PostMapping("/auth/password-reset")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void resetPassword(@Valid @RequestBody PasswordResetRequest body, HttpServletRequest request) {
        emailCodeService.resetPassword(body.identifier(), body.code(), body.newPassword(), RequestOrigin.of(request));
    }
}
