package com.example.zolieapi.controller;

import com.example.zolieapi.dto.request.DeviceRequest;
import com.example.zolieapi.dto.request.NotificationPreferencesRequest;
import com.example.zolieapi.dto.request.UpdateSettingsRequest;
import com.example.zolieapi.dto.response.DeviceResponse;
import com.example.zolieapi.dto.response.NotificationPreferencesResponse;
import com.example.zolieapi.dto.response.SettingsResponse;
import com.example.zolieapi.security.CurrentUser;
import com.example.zolieapi.security.RequestOrigin;
import com.example.zolieapi.service.LoginActivityService;
import com.example.zolieapi.service.SettingsService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/me")
@RequiredArgsConstructor
public class SettingsController {

    private final SettingsService settingsService;
    private final CurrentUser currentUser;
    private final LoginActivityService loginActivityService;

    @GetMapping("/settings")
    public SettingsResponse getSettings() {
        return settingsService.getSettings(currentUser.id());
    }

    @PatchMapping("/settings")
    public SettingsResponse updateSettings(@Valid @RequestBody UpdateSettingsRequest request) {
        return settingsService.updateSettings(currentUser.id(), request);
    }

    @GetMapping("/notification-preferences")
    public NotificationPreferencesResponse getNotificationPreferences() {
        return settingsService.getNotificationPreferences(currentUser.id());
    }

    @PutMapping("/notification-preferences")
    public NotificationPreferencesResponse updateNotificationPreferences(
            @Valid @RequestBody NotificationPreferencesRequest request) {
        return settingsService.updateNotificationPreferences(currentUser.id(), request);
    }

    @PostMapping("/devices")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void registerDevice(@Valid @RequestBody DeviceRequest request, HttpServletRequest http) {
        UUID userId = currentUser.id();
        if (settingsService.registerDevice(userId, request.token(), request.deviceName())) {
            loginActivityService.recordDevice(userId, request.deviceName(), RequestOrigin.of(http));
        }
    }

    @GetMapping("/devices")
    public List<DeviceResponse> listDevices() {
        return settingsService.listDevices(currentUser.id());
    }

    @DeleteMapping("/devices/{token}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void removeDevice(@PathVariable String token) {
        settingsService.removeDevice(currentUser.idAllowingSuspended(), token);
    }
}
