package com.example.zolieapi.controller;

import com.example.zolieapi.common.CursorPage;
import com.example.zolieapi.dto.request.MuteRequest;
import com.example.zolieapi.dto.response.MuteResponse;
import com.example.zolieapi.security.CurrentUser;
import com.example.zolieapi.service.MuteService;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequiredArgsConstructor
public class MuteController {

    private final MuteService muteService;
    private final CurrentUser currentUser;

    @PutMapping("/users/{id}/mute")
    public MuteResponse mute(@PathVariable UUID id, @RequestBody(required = false) MuteRequest request) {
        return muteService.mute(currentUser.id(), id, request);
    }

    @DeleteMapping("/users/{id}/mute")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void unmute(@PathVariable UUID id) {
        muteService.unmute(currentUser.id(), id);
    }

    @GetMapping("/me/muted")
    public CursorPage<MuteResponse> listMuted(@RequestParam(required = false) String cursor,
                                              @RequestParam(required = false) Integer limit) {
        return muteService.listMuted(currentUser.id(), cursor, limit);
    }
}
