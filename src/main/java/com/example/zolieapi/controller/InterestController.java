package com.example.zolieapi.controller;

import com.example.zolieapi.dto.request.UpdateInterestsRequest;
import com.example.zolieapi.dto.response.InterestResponse;
import com.example.zolieapi.security.CurrentUser;
import com.example.zolieapi.service.InterestService;
import io.swagger.v3.oas.annotations.security.SecurityRequirements;
import jakarta.validation.Valid;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequiredArgsConstructor
public class InterestController {

    private final InterestService interestService;
    private final CurrentUser currentUser;

    @GetMapping("/interests")
    @SecurityRequirements
    public List<InterestResponse> listAll() {
        return interestService.listAll();
    }

    @GetMapping("/me/interests")
    public List<InterestResponse> listMine() {
        return interestService.listMine(currentUser.id());
    }

    @PutMapping("/me/interests")
    public List<InterestResponse> replaceMine(@Valid @RequestBody UpdateInterestsRequest request) {
        return interestService.replaceMine(currentUser.id(), request.interestIds());
    }
}
