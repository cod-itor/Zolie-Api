package com.example.zolieapi.service;

import com.example.zolieapi.common.CursorPage;
import com.example.zolieapi.dto.request.AdminUserActionRequest;
import com.example.zolieapi.dto.request.ModerationActionRequest;
import com.example.zolieapi.dto.response.AdminActionResponse;
import com.example.zolieapi.dto.response.AdminStatsResponse;
import com.example.zolieapi.dto.response.AdminUserRowResponse;
import com.example.zolieapi.dto.response.AdminReportResponse;
import com.example.zolieapi.dto.response.AdminUserResponse;
import java.util.UUID;

public interface AdminService {

    CursorPage<AdminReportResponse> listReports(String status, String cursor, Integer limit);

    AdminReportResponse act(UUID adminId, UUID reportId, ModerationActionRequest request);

    AdminUserResponse getUser(UUID userId);

    CursorPage<AdminUserRowResponse> listUsers(String query, String status, String verified, String cursor,
                                               Integer limit);

    CursorPage<AdminActionResponse> listActions(String cursor, Integer limit);

    AdminUserResponse actOnUser(UUID adminId, UUID userId, AdminUserActionRequest request);

    AdminStatsResponse stats();
}
