package com.example.zolieapi.service;

import com.example.zolieapi.common.CursorPage;
import com.example.zolieapi.dto.response.LoginEventResponse;
import com.example.zolieapi.dto.response.NotMeResponse;
import com.example.zolieapi.model.enums.LoginMethod;
import com.example.zolieapi.security.RequestOrigin;
import java.time.Instant;
import java.util.UUID;

public interface LoginActivityService {

    void recordLogin(String firebaseUid, LoginMethod method, RequestOrigin origin);

    void recordDevice(UUID userId, String deviceName, RequestOrigin origin);

    CursorPage<LoginEventResponse> list(UUID userId, Instant authTime, RequestOrigin origin, String cursor,
                                        Integer limit);

    NotMeResponse notMe(UUID userId, UUID eventId);

    NotMeResponse notMeByLink(String token, RequestOrigin origin);
}
