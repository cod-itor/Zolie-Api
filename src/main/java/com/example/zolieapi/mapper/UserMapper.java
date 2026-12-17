package com.example.zolieapi.mapper;

import com.example.zolieapi.dto.response.UserSummaryResponse;
import com.example.zolieapi.model.User;
import com.example.zolieapi.repository.FollowRepository;
import com.example.zolieapi.repository.FollowRepository.StatusRow;
import com.example.zolieapi.repository.UserRepository;
import com.example.zolieapi.security.Viewer;
import com.example.zolieapi.service.MediaService;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class UserMapper {

    public static final String NONE = "none";
    public static final String REQUESTED = "requested";
    public static final String FOLLOWING = "following";
    private static final String ACCEPTED = "accepted";

    private final UserRepository userRepository;
    private final FollowRepository followRepository;
    private final MediaService mediaService;

    public UserSummaryResponse toSummary(User user) {
        return toSummaries(List.of(user)).get(0);
    }

    public List<UserSummaryResponse> toSummaries(List<User> users) {
        Map<UUID, String> avatars = mediaService.urls(users.stream().map(User::getProfilePhotoId).toList());
        return users.stream()
                .map(user -> new UserSummaryResponse(user.getId(), user.getUsername(), user.getDisplayName(),
                        avatars.get(user.getProfilePhotoId()), user.isVerified()))
                .toList();
    }

    public Map<UUID, UserSummaryResponse> summariesById(Collection<UUID> userIds) {
        List<User> users = userRepository.findAllById(userIds.stream().distinct().toList());
        return toSummaries(users).stream().collect(Collectors.toMap(UserSummaryResponse::id, Function.identity()));
    }

    public List<UserSummaryResponse> toSummaries(UUID viewerId, List<User> users) {
        if (Viewer.isGuest(viewerId)) {
            return toSummaries(users);
        }
        Map<UUID, String> statuses = followStatuses(viewerId, users.stream().map(User::getId).toList());
        return toSummaries(users).stream()
                .map(summary -> new UserSummaryResponse(summary.id(), summary.username(), summary.displayName(),
                        summary.avatarUrl(), summary.verified(), statuses.getOrDefault(summary.id(), NONE),
                        summary.id().equals(viewerId)))
                .toList();
    }

    public Map<UUID, UserSummaryResponse> summariesById(UUID viewerId, Collection<UUID> userIds) {
        List<User> users = userRepository.findAllById(userIds.stream().distinct().toList());
        return toSummaries(viewerId, users).stream()
                .collect(Collectors.toMap(UserSummaryResponse::id, Function.identity()));
    }

    public Map<UUID, String> followStatuses(UUID viewerId, Collection<UUID> userIds) {
        if (userIds.isEmpty() || Viewer.isGuest(viewerId)) {
            return new HashMap<>();
        }
        return followRepository.findStatuses(viewerId, userIds.stream().distinct().toList()).stream()
                .collect(Collectors.toMap(StatusRow::getUserId,
                        row -> ACCEPTED.equals(row.getStatus()) ? FOLLOWING : REQUESTED));
    }
}
