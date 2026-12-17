package com.example.zolieapi.service.impl;

import com.example.zolieapi.model.enums.StoryAudience;
import com.example.zolieapi.model.enums.Visibility;
import com.example.zolieapi.repository.CloseFriendRepository;
import com.example.zolieapi.repository.FollowRepository;
import com.example.zolieapi.repository.MuteRepository;
import com.example.zolieapi.service.LiveAudienceService;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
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
    private final MuteRepository muteRepository;

    @Override
    public List<UUID> postAudience(UUID authorId, Visibility visibility) {
        List<UUID> audience = switch (visibility) {
            case PUBLIC, FOLLOWERS -> followRepository.findLiveAudience(authorId);
            case CLOSE_FRIENDS -> closeFriendRepository.findLiveAudience(authorId);
            case PRIVATE -> List.of();
        };
        return withoutMuters(audience, muteRepository.findPostMuters(authorId));
    }

    @Override
    public List<UUID> storyAudience(UUID authorId, StoryAudience audience) {
        List<UUID> viewers = switch (audience) {
            case EVERYONE -> followRepository.findLiveAudience(authorId);
            case CLOSE_FRIENDS -> closeFriendRepository.findLiveAudience(authorId);
        };
        return withoutMuters(viewers, muteRepository.findStoryMuters(authorId));
    }

    private List<UUID> withoutMuters(List<UUID> audience, List<UUID> muters) {
        if (audience.isEmpty() || muters.isEmpty()) {
            return audience;
        }
        Set<UUID> muted = new HashSet<>(muters);
        return audience.stream().filter(userId -> !muted.contains(userId)).toList();
    }
}
