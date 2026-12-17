package com.example.zolieapi.controller;

import com.example.zolieapi.common.CursorPage;
import com.example.zolieapi.dto.request.MarkNotificationsReadRequest;
import com.example.zolieapi.dto.response.GroupedNotificationResponse;
import com.example.zolieapi.dto.response.NotificationResponse;
import com.example.zolieapi.dto.response.UnreadCountResponse;
import com.example.zolieapi.security.CurrentUser;
import com.example.zolieapi.service.NotificationService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/notifications")
@RequiredArgsConstructor
public class NotificationController {

    private final NotificationService notificationService;
    private final CurrentUser currentUser;

    @GetMapping
    @Operation(description = "With grouped=true, likes, reactions and comments on the same post, Reel or comment "
            + "within 24 hours come as one item with actors (first 3) and actorCount.")
    @ApiResponse(responseCode = "200", content = @Content(schema = @Schema(oneOf = {
            NotificationPage.class, GroupedNotificationPage.class})))
    public CursorPage<?> list(@RequestParam(required = false) String cursor,
                              @RequestParam(required = false) Integer limit,
                              @RequestParam(required = false) Boolean grouped) {
        if (Boolean.TRUE.equals(grouped)) {
            return notificationService.listGrouped(currentUser.id(), cursor, limit);
        }
        return notificationService.list(currentUser.id(), cursor, limit);
    }

    record NotificationPage(List<NotificationResponse> items, String nextCursor) {
    }

    record GroupedNotificationPage(List<GroupedNotificationResponse> items, String nextCursor) {
    }

    @GetMapping("/unread-count")
    public UnreadCountResponse unreadCount() {
        return notificationService.unreadCount(currentUser.id());
    }

    @PostMapping("/read")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void markRead(@RequestBody(required = false) MarkNotificationsReadRequest request) {
        UUID upToId = request == null ? null : request.upToId();
        notificationService.markRead(currentUser.id(), upToId);
    }
}
