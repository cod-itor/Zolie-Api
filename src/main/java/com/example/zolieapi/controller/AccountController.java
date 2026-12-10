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

@RestController
@RequestMapping("/me")
@RequiredArgsConstructor
public class AccountController {

    private final AccountService accountService;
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
        accountService.deleteAccount(currentUser.idAllowingSuspended());
    }
}
