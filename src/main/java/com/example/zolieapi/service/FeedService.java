package com.example.zolieapi.service;

import com.example.zolieapi.common.CursorPage;
import com.example.zolieapi.dto.response.ExploreItemResponse;
import com.example.zolieapi.dto.response.InterestChipResponse;
import com.example.zolieapi.dto.response.PostResponse;
import java.util.List;
import java.util.UUID;

public interface FeedService {

    CursorPage<PostResponse> home(UUID viewerId, String tab, String cursor, Integer limit);

    CursorPage<ExploreItemResponse> explore(UUID viewerId, Integer interestId, String cursor, Integer limit);

    List<InterestChipResponse> exploreInterests(UUID viewerId);

    CursorPage<PostResponse> placePosts(UUID viewerId, UUID placeId, String cursor, Integer limit);

    boolean isColdStart(UUID viewerId);
}
