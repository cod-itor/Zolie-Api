package com.example.zolieapi.service;

import com.example.zolieapi.common.CursorPage;
import com.example.zolieapi.dto.response.ActivityResponse;
import java.util.UUID;

public interface ActivityService {

    CursorPage<ActivityResponse> list(UUID userId, String type, String cursor, Integer limit);
}
