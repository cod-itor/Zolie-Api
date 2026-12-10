package com.example.zolieapi.controller;

import com.example.zolieapi.common.CursorPage;
import com.example.zolieapi.dto.request.DatingActionRequest;
import com.example.zolieapi.dto.request.DatingIntroRequest;
import com.example.zolieapi.dto.request.DatingLocationRequest;
import com.example.zolieapi.dto.request.DatingPhotosRequest;
import com.example.zolieapi.dto.request.DatingPreferencesRequest;
import com.example.zolieapi.dto.request.DatingProfileRequest;
import com.example.zolieapi.dto.request.DatingStatusRequest;
import com.example.zolieapi.dto.request.PromptAnswersRequest;
import com.example.zolieapi.dto.response.CountResponse;
import com.example.zolieapi.dto.response.DatingPromptResponse;
import com.example.zolieapi.dto.response.DatingLikeResponse;
import com.example.zolieapi.dto.response.DatingPreferencesResponse;
import com.example.zolieapi.dto.response.DatingProfileResponse;
import com.example.zolieapi.dto.response.DiscoveryResponse;
import com.example.zolieapi.dto.response.EligibilityResponse;
import com.example.zolieapi.dto.response.MatchResponse;
import com.example.zolieapi.dto.response.ReceivedLikeResponse;
import com.example.zolieapi.security.CurrentUser;
import com.example.zolieapi.service.DatingService;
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
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/dating")
@RequiredArgsConstructor
public class DatingController {

    private final DatingService datingService;
    private final CurrentUser currentUser;

    @GetMapping("/eligibility")
    public EligibilityResponse eligibility() {
        return datingService.eligibility(currentUser.id());
    }

    @GetMapping("/profile")
    public DatingProfileResponse getProfile() {
        return datingService.getProfile(currentUser.id());
    }

    @PutMapping("/profile")
    public DatingProfileResponse saveProfile(@Valid @RequestBody DatingProfileRequest request) {
        return datingService.saveProfile(currentUser.id(), request);
    }

    @PutMapping("/profile/photos")
    public DatingProfileResponse replacePhotos(@Valid @RequestBody DatingPhotosRequest request) {
        return datingService.replacePhotos(currentUser.id(), request.mediaIds());
    }

    @GetMapping("/prompts")
    public List<DatingPromptResponse> listPrompts() {
        return datingService.listPrompts();
    }

    @PutMapping("/profile/prompts")
    public DatingProfileResponse replacePromptAnswers(@Valid @RequestBody PromptAnswersRequest request) {
        return datingService.replacePromptAnswers(currentUser.id(), request.answers());
    }

    @GetMapping("/likes/received/count")
    public CountResponse countReceivedThisWeek() {
        return datingService.countReceivedThisWeek(currentUser.id());
    }

    @PatchMapping("/profile/status")
    public DatingProfileResponse changeStatus(@Valid @RequestBody DatingStatusRequest request) {
        return datingService.changeStatus(currentUser.id(), request.status());
    }

    @GetMapping("/preferences")
    public DatingPreferencesResponse getPreferences() {
        return datingService.getPreferences(currentUser.id());
    }

    @PutMapping("/preferences")
    public DatingPreferencesResponse savePreferences(@Valid @RequestBody DatingPreferencesRequest request) {
        return datingService.savePreferences(currentUser.id(), request);
    }

    @PutMapping("/location")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void updateLocation(@Valid @RequestBody DatingLocationRequest request) {
        datingService.updateLocation(currentUser.id(), request);
    }

    @GetMapping("/discovery")
    public DiscoveryResponse discover(@RequestParam(required = false) Integer limit) {
        return datingService.discover(currentUser.id(), limit);
    }

    @PostMapping("/likes")
    public DatingLikeResponse like(@Valid @RequestBody DatingActionRequest request) {
        return datingService.like(currentUser.id(), request.toUserId());
    }

    @PostMapping("/passes")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void pass(@Valid @RequestBody DatingActionRequest request) {
        datingService.pass(currentUser.id(), request.toUserId());
    }

    @PostMapping("/intros")
    public DatingLikeResponse sendIntro(@Valid @RequestBody DatingIntroRequest request) {
        return datingService.sendIntro(currentUser.id(), request.toUserId(), request.message(),
                request.promptAnswerId());
    }

    @GetMapping("/likes/received")
    public CursorPage<ReceivedLikeResponse> listReceivedLikes(@RequestParam(required = false) String cursor,
                                                              @RequestParam(required = false) Integer limit) {
        return datingService.listReceivedLikes(currentUser.id(), false, cursor, limit);
    }

    @GetMapping("/intros/received")
    public CursorPage<ReceivedLikeResponse> listReceivedIntros(@RequestParam(required = false) String cursor,
                                                               @RequestParam(required = false) Integer limit) {
        return datingService.listReceivedLikes(currentUser.id(), true, cursor, limit);
    }

    @GetMapping("/matches")
    public CursorPage<MatchResponse> listMatches(@RequestParam(required = false) String cursor,
                                                 @RequestParam(required = false) Integer limit) {
        return datingService.listMatches(currentUser.id(), cursor, limit);
    }

    @DeleteMapping("/matches/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void unmatch(@PathVariable UUID id) {
        datingService.unmatch(currentUser.id(), id);
    }
}
