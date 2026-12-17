package com.example.zolieapi.controller;

import com.example.zolieapi.dto.request.HiddenWordsRequest;
import com.example.zolieapi.dto.response.HiddenWordsResponse;
import com.example.zolieapi.security.CurrentUser;
import com.example.zolieapi.service.HiddenWordsService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequiredArgsConstructor
public class HiddenWordsController {

    private final HiddenWordsService hiddenWordsService;
    private final CurrentUser currentUser;

    @GetMapping("/me/hidden-words")
    public HiddenWordsResponse get() {
        return hiddenWordsService.get(currentUser.id());
    }

    @PutMapping("/me/hidden-words")
    public HiddenWordsResponse update(@Valid @RequestBody HiddenWordsRequest request) {
        return hiddenWordsService.update(currentUser.id(), request);
    }
}
