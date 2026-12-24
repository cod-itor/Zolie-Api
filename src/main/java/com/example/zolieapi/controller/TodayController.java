package com.example.zolieapi.controller;

import com.example.zolieapi.dto.response.TodayProvinceResponse;
import com.example.zolieapi.dto.response.TodayResponse;
import com.example.zolieapi.security.CurrentUser;
import com.example.zolieapi.security.Viewer;
import com.example.zolieapi.today.TodayService;
import io.swagger.v3.oas.annotations.security.SecurityRequirements;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/today")
@RequiredArgsConstructor
@SecurityRequirements
public class TodayController {

    private final TodayService todayService;
    private final CurrentUser currentUser;

    @GetMapping
    public ResponseEntity<TodayResponse> today(@RequestParam(required = false) String province) {
        UUID viewer = currentUser.idOrGuest();
        TodayResponse response = todayService.get(Viewer.isGuest(viewer) ? null : viewer, province);
        return ResponseEntity.ok().cacheControl(CacheControl.maxAge(Duration.ofSeconds(60)).cachePrivate()).body(response);
    }

    @GetMapping("/provinces")
    public List<TodayProvinceResponse> provinces() {
        return todayService.provinces();
    }
}
