package com.example.zolieapi.service;

import com.example.zolieapi.dto.request.HighlightRequest;
import com.example.zolieapi.dto.response.HighlightDetailResponse;
import com.example.zolieapi.dto.response.HighlightResponse;
import java.util.List;
import java.util.UUID;

public interface HighlightService {

    HighlightResponse create(UUID userId, HighlightRequest request);

    HighlightResponse update(UUID userId, UUID highlightId, HighlightRequest request);

    void delete(UUID userId, UUID highlightId);

    void addStory(UUID userId, UUID highlightId, UUID storyId);

    void removeStory(UUID userId, UUID highlightId, UUID storyId);

    List<HighlightResponse> listByUser(UUID viewerId, UUID ownerId);

    HighlightDetailResponse get(UUID viewerId, UUID highlightId);
}
