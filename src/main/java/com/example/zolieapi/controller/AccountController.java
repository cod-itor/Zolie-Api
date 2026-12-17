package com.example.zolieapi.controller;

import com.example.zolieapi.dto.request.DeletionRequest;
import com.example.zolieapi.dto.request.SyncRequest;
import com.example.zolieapi.dto.request.UpdateProfileRequest;
import com.example.zolieapi.dto.response.DeletionResponse;
import com.example.zolieapi.dto.response.MeResponse;
import com.example.zolieapi.security.CurrentUser;
import com.example.zolieapi.service.AccountService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import jakarta.servlet.http.HttpServletRequest;
import com.example.zolieapi.service.EmailCodeService;
import com.example.zolieapi.dto.response.EmailCodeSentResponse;
import com.example.zolieapi.dto.request.EmailCodeConfirmRequest;
import com.example.zolieapi.security.RequestOrigin;
import com.example.zolieapi.security.AuthUser;

@RestController
@RequestMapping("/me")
@RequiredArgsConstructor
public class AccountController {

    private final AccountService accountService;
    private final EmailCodeService emailCodeService;
    private final CurrentUser currentUser;

    @PostMapping("/sync")
    public MeResponse sync(@Valid @RequestBody SyncRequest request) {
        return accountService.sync(currentUser.principal(), request);
    }

    @GetMapping
    public MeResponse getMe() {
        return accountService.getMe(currentUser.idAllowingSuspended());
    }

    @PatchMapping
    public MeResponse updateProfile(@Valid @RequestBody UpdateProfileRequest request) {
        return accountService.updateProfile(currentUser.id(), request);
    }

    @PostMapping("/deletion-request")
    public DeletionResponse requestDeletion(@Valid @RequestBody(required = false) DeletionRequest request) {
        return accountService.requestDeletion(currentUser.idAllowingSuspended(), request == null ? null : request.reason());
    }

    @DeleteMapping("/deletion-request")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void cancelDeletion() {
        accountService.cancelDeletion(currentUser.idAllowingSuspended());
    }

    @PostMapping("/sessions/revoke")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void revokeOtherSessions() {
        accountService.revokeOtherSessions(currentUser.id());
    }

    @DeleteMapping
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteAccount() {
        AuthUser principal = currentUser.principal();
        if (!principal.isSynced()) {
            accountService.deleteAccountWithoutProfile(principal.firebaseUid());
            return;
        }
        accountService.deleteAccount(currentUser.idAllowingSuspended());
    }

    @PostMapping("/email-verification")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public EmailCodeSentResponse sendVerificationCode(HttpServletRequest request) {
        return emailCodeService.requestVerification(currentUser.principal(), RequestOrigin.of(request));
    }

    @PostMapping("/email-verification/confirm")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void confirmVerificationCode(@Valid @RequestBody EmailCodeConfirmRequest body, HttpServletRequest request) {
        emailCodeService.confirmVerification(currentUser.principal(), body.code(), RequestOrigin.of(request));
    }
}
