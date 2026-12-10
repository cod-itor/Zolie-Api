package com.example.zolieapi.controller;

import com.example.zolieapi.common.CursorPage;
import com.example.zolieapi.dto.request.CreateReportRequest;
import com.example.zolieapi.dto.response.ReportResponse;
import com.example.zolieapi.security.CurrentUser;
import com.example.zolieapi.service.ReportService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequiredArgsConstructor
public class ReportController {

    private final ReportService reportService;
    private final CurrentUser currentUser;

    @PostMapping("/reports")
    @ResponseStatus(HttpStatus.CREATED)
    public ReportResponse create(@Valid @RequestBody CreateReportRequest request) {
        return reportService.create(currentUser.id(), request);
    }

    @GetMapping("/me/reports")
    public CursorPage<ReportResponse> listMine(@RequestParam(required = false) String cursor,
                                               @RequestParam(required = false) Integer limit) {
        return reportService.listMine(currentUser.id(), cursor, limit);
    }
}
