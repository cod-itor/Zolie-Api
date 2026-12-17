package com.example.zolieapi.service;

import com.example.zolieapi.common.CursorPage;
import com.example.zolieapi.dto.response.UserSummaryResponse;
import java.util.UUID;

public interface RestrictService {

    void restrict(UUID userId, UUID targetId);

    void unrestrict(UUID userId, UUID targetId);

    CursorPage<UserSummaryResponse> listRestricted(UUID userId, String cursor, Integer limit);

    boolean isRestricted(UUID restricterId, UUID restrictedId);
}
