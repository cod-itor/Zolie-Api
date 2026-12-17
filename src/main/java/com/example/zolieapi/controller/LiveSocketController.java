package com.example.zolieapi.controller;

import com.example.zolieapi.dto.request.WatchRequest;
import com.example.zolieapi.exception.ApiException;
import com.example.zolieapi.exception.ErrorCode;
import com.example.zolieapi.exception.ErrorResponse;
import com.example.zolieapi.security.RateLimiter;
import com.example.zolieapi.service.WatchService;
import java.security.Principal;
import java.time.Duration;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.messaging.handler.annotation.Header;
import org.springframework.messaging.handler.annotation.MessageExceptionHandler;
import org.springframework.messaging.handler.annotation.MessageMapping;
import org.springframework.messaging.handler.annotation.Payload;
import org.springframework.messaging.simp.SimpMessageHeaderAccessor;
import org.springframework.messaging.simp.annotation.SendToUser;
import org.springframework.stereotype.Controller;

@Controller
@RequiredArgsConstructor
public class LiveSocketController {

    private final WatchService watchService;
    private final RateLimiter rateLimiter;

    @MessageMapping("/watch")
    public void watch(@Payload WatchRequest request, Principal principal,
                      @Header(SimpMessageHeaderAccessor.SESSION_ID_HEADER) String sessionId) {
        UUID userId = UUID.fromString(principal.getName());
        rateLimiter.check("watch", userId, 60, Duration.ofMinutes(1));
        watchService.watch(userId, sessionId, request);
    }

    @MessageExceptionHandler(ApiException.class)
    @SendToUser(destinations = "/queue/errors", broadcast = false)
    public ErrorResponse handleError(ApiException e) {
        return ErrorResponse.of(e.getCode(), e.getMessage());
    }

    @MessageExceptionHandler(Exception.class)
    @SendToUser(destinations = "/queue/errors", broadcast = false)
    public ErrorResponse handleInvalidMessage(Exception e) {
        return ErrorResponse.of(ErrorCode.VALIDATION_FAILED, ErrorCode.VALIDATION_FAILED.getDefaultMessage());
    }
}
