package com.example.zolieapi.controller;

import com.example.zolieapi.dto.request.TodayAlertPatchRequest;
import com.example.zolieapi.dto.request.TodayAlertRequest;
import com.example.zolieapi.dto.request.TodayExchangeOverrideRequest;
import com.example.zolieapi.dto.request.TodayFuelRequest;
import com.example.zolieapi.dto.request.TodayHolidaysRequest;
import com.example.zolieapi.dto.response.TodayResponse.Alert;
import com.example.zolieapi.dto.response.TodayResponse.Exchange;
import com.example.zolieapi.dto.response.TodayResponse.Fuel;
import com.example.zolieapi.dto.response.TodayResponse.Holiday;
import com.example.zolieapi.security.CurrentUser;
import com.example.zolieapi.today.TodayAdminService;
import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/admin/today")
@RequiredArgsConstructor
public class AdminTodayController {

    private final TodayAdminService adminService;
    private final CurrentUser currentUser;

    @PostMapping("/alerts")
    @ResponseStatus(HttpStatus.CREATED)
    public Alert createAlert(@Valid @RequestBody TodayAlertRequest request) {
        return adminService.createAlert(currentUser.id(), request);
    }

    @PatchMapping("/alerts/{id}")
    public Alert updateAlert(@PathVariable UUID id, @Valid @RequestBody TodayAlertPatchRequest request) {
        return adminService.updateAlert(id, request);
    }

    @DeleteMapping("/alerts/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteAlert(@PathVariable UUID id) {
        adminService.deleteAlert(id);
    }

    @PutMapping("/fuel")
    public Fuel putFuel(@Valid @RequestBody TodayFuelRequest request) {
        return adminService.putFuel(request);
    }

    @PutMapping("/holidays")
    public List<Holiday> putHolidays(@Valid @RequestBody TodayHolidaysRequest request) {
        return adminService.putHolidays(request);
    }

    @PutMapping("/exchange")
    public Exchange putExchange(@Valid @RequestBody TodayExchangeOverrideRequest request) {
        return adminService.putExchangeOverride(request);
    }

    @DeleteMapping("/exchange")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteExchange() {
        adminService.deleteExchangeOverride();
    }
}
