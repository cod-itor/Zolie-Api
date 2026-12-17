package com.example.zolieapi.service;

import com.example.zolieapi.dto.request.HiddenWordsRequest;
import com.example.zolieapi.dto.response.HiddenWordsResponse;
import java.util.UUID;

public interface HiddenWordsService {

    HiddenWordsResponse get(UUID userId);

    HiddenWordsResponse update(UUID userId, HiddenWordsRequest request);

    boolean isHiddenFor(UUID ownerId, String text);
}
