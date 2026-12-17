package com.example.zolieapi.service;

import com.example.zolieapi.model.enums.StoryAudience;
import com.example.zolieapi.model.enums.Visibility;
import java.util.List;
import java.util.UUID;

public interface LiveAudienceService {

    List<UUID> postAudience(UUID authorId, Visibility visibility);

    List<UUID> storyAudience(UUID authorId, StoryAudience audience);
}
