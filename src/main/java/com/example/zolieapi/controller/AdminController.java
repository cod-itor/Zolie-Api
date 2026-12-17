package com.example.zolieapi.controller;

import com.example.zolieapi.common.CursorPage;
import com.example.zolieapi.dto.request.AdminUserActionRequest;
import com.example.zolieapi.dto.request.ModerationActionRequest;
import com.example.zolieapi.dto.response.AdminActionResponse;
import com.example.zolieapi.dto.response.AdminReportResponse;
import com.example.zolieapi.dto.response.AdminStatsResponse;
import com.example.zolieapi.dto.response.AdminUserResponse;
import com.example.zolieapi.dto.response.AdminUserRowResponse;
import com.example.zolieapi.security.CurrentUser;
import com.example.zolieapi.service.AdminService;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/admin")
@RequiredArgsConstructor
public class AdminController {

    private final AdminService adminService;
    private final CurrentUser currentUser;

    @GetMapping("/reports")
    public CursorPage<AdminReportResponse> listReports(
            @Parameter(schema = @Schema(allowableValues = {"open", "reviewing", "resolved", "dismissed"}))
            @RequestParam(defaultValue = "open") String status,
            @RequestParam(required = false) String cursor,
            @RequestParam(required = false) Integer limit) {
        return adminService.listReports(status, cursor, limit);
    }

    @PostMapping("/reports/{id}/actions")
    public AdminReportResponse act(@PathVariable UUID id, @Valid @RequestBody ModerationActionRequest request) {
        return adminService.act(currentUser.id(), id, request);
    }

    @GetMapping("/users/{id}")
    public AdminUserResponse getUser(@PathVariable UUID id) {
        return adminService.getUser(id);
    }

    @GetMapping("/users")
    public CursorPage<AdminUserRowResponse> listUsers(
            @RequestParam(required = false) String q,
            @Parameter(schema = @Schema(allowableValues = {"active", "suspended", "deactivated", "deleting"}))
            @RequestParam(required = false) String status,
            @Parameter(schema = @Schema(allowableValues = {"true", "false"}))
            @RequestParam(required = false) String verified,
            @RequestParam(required = false) String cursor,
            @RequestParam(required = false) Integer limit) {
        return adminService.listUsers(q, status, verified, cursor, limit);
    }

    @PostMapping("/users/{id}/actions")
    public AdminUserResponse actOnUser(@PathVariable UUID id, @Valid @RequestBody AdminUserActionRequest request) {
        return adminService.actOnUser(currentUser.id(), id, request);
    }

    @GetMapping("/actions")
    public CursorPage<AdminActionResponse> listActions(
            @RequestParam(required = false) String cursor,
            @RequestParam(required = false) Integer limit) {
        return adminService.listActions(cursor, limit);
    }

    @GetMapping("/stats")
    public AdminStatsResponse stats() {
        return adminService.stats();
    }
}
