package com.example.zolieapi.service;

import com.example.zolieapi.common.CursorPage;
import com.example.zolieapi.dto.request.MuteRequest;
import com.example.zolieapi.dto.response.MuteResponse;
import java.util.UUID;

public interface MuteService {

    MuteResponse mute(UUID userId, UUID targetId, MuteRequest request);

    void unmute(UUID userId, UUID targetId);

    CursorPage<MuteResponse> listMuted(UUID userId, String cursor, Integer limit);
}
