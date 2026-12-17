package com.example.zolieapi.service.impl;

import com.example.zolieapi.model.enums.StoryAudience;
import com.example.zolieapi.model.enums.Visibility;
import com.example.zolieapi.repository.CloseFriendRepository;
import com.example.zolieapi.repository.FollowRepository;
import com.example.zolieapi.service.LiveAudienceService;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class LiveAudienceServiceImpl implements LiveAudienceService {

    private final FollowRepository followRepository;
    private final CloseFriendRepository closeFriendRepository;

    @Override
    public List<UUID> postAudience(UUID authorId, Visibility visibility) {
        return switch (visibility) {
            case PUBLIC, FOLLOWERS -> followRepository.findLiveAudience(authorId);
            case CLOSE_FRIENDS -> closeFriendRepository.findLiveAudience(authorId);
            case PRIVATE -> List.of();
        };
    }

    @Override
    public List<UUID> storyAudience(UUID authorId, StoryAudience audience) {
        return switch (audience) {
            case EVERYONE -> followRepository.findLiveAudience(authorId);
            case CLOSE_FRIENDS -> closeFriendRepository.findLiveAudience(authorId);
        };
    }
}
