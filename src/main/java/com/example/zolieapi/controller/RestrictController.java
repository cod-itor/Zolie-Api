package com.example.zolieapi.controller;

import com.example.zolieapi.common.CursorPage;
import com.example.zolieapi.dto.response.UserSummaryResponse;
import com.example.zolieapi.security.CurrentUser;
import com.example.zolieapi.service.RestrictService;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequiredArgsConstructor
public class RestrictController {

    private final RestrictService restrictService;
    private final CurrentUser currentUser;

    @PutMapping("/users/{id}/restrict")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void restrict(@PathVariable UUID id) {
        restrictService.restrict(currentUser.id(), id);
    }

    @DeleteMapping("/users/{id}/restrict")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void unrestrict(@PathVariable UUID id) {
        restrictService.unrestrict(currentUser.id(), id);
    }

    @GetMapping("/me/restricted")
    public CursorPage<UserSummaryResponse> listRestricted(@RequestParam(required = false) String cursor,
                                                          @RequestParam(required = false) Integer limit) {
        return restrictService.listRestricted(currentUser.id(), cursor, limit);
    }
}
