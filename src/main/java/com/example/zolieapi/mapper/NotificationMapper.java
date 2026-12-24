package com.example.zolieapi.mapper;

import com.example.zolieapi.common.Enums;
import com.example.zolieapi.dto.response.GroupedNotificationResponse;
import com.example.zolieapi.dto.response.NotificationResponse;
import com.example.zolieapi.dto.response.UserSummaryResponse;
import com.example.zolieapi.model.Notification;
import com.example.zolieapi.repository.NotificationRepository.GroupRow;
import com.example.zolieapi.model.enums.NotificationTarget;
import com.example.zolieapi.repository.CommentRepository;
import com.example.zolieapi.repository.StoryStickerRepository;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Set;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class NotificationMapper {

    private static final int GROUP_PREVIEW = 3;

    private final UserMapper userMapper;
    private final CommentRepository commentRepository;
    private final StoryStickerRepository stickerRepository;

    private record Parents(UUID postId, UUID reelId, UUID storyId) {

        static final Parents NONE = new Parents(null, null, null);
    }

    private Map<UUID, Parents> parentsOf(Collection<Notification> notifications) {
        Set<UUID> commentIds = new HashSet<>();
        Set<UUID> stickerIds = new HashSet<>();
        for (Notification notification : notifications) {
            if (notification.getTargetId() == null) {
                continue;
            }
            if (notification.getTargetType() == NotificationTarget.COMMENT) {
                commentIds.add(notification.getTargetId());
            } else if (notification.getTargetType() == NotificationTarget.STORY_STICKER) {
                stickerIds.add(notification.getTargetId());
            }
        }
        Map<UUID, Parents> found = new HashMap<>();
        if (!commentIds.isEmpty()) {
            commentRepository.findParents(commentIds).forEach(row ->
                    found.put(row.getId(), new Parents(row.getPostId(), row.getReelId(), null)));
        }
        if (!stickerIds.isEmpty()) {
            stickerRepository.findAllById(stickerIds).forEach(sticker ->
                    found.put(sticker.getId(), new Parents(null, null, sticker.getStoryId())));
        }
        Map<UUID, Parents> result = new HashMap<>();
        for (Notification notification : notifications) {
            UUID target = notification.getTargetId();
            Parents parents = notification.getTargetType() == null ? Parents.NONE : switch (notification.getTargetType()) {
                case POST -> new Parents(target, null, null);
                case REEL -> new Parents(null, target, null);
                case STORY -> new Parents(null, null, target);
                case COMMENT, STORY_STICKER -> found.getOrDefault(target, Parents.NONE);
                default -> Parents.NONE;
            };
            result.put(notification.getId(), parents);
        }
        return result;
    }

    public NotificationResponse toResponse(Notification notification) {
        return toResponses(List.of(notification)).get(0);
    }

    public List<NotificationResponse> toResponses(List<Notification> notifications) {
        Map<UUID, UserSummaryResponse> actors = userMapper.summariesById(notifications.stream()
                .map(Notification::getActorId)
                .filter(Objects::nonNull)
                .toList());
        Map<UUID, Parents> parents = parentsOf(notifications);
        return notifications.stream()
                .map(notification -> new NotificationResponse(
                        notification.getId(),
                        Enums.value(notification.getType()),
                        actors.get(notification.getActorId()),
                        Enums.value(notification.getTargetType()),
                        notification.getTargetId(),
                        parents.get(notification.getId()).postId(),
                        parents.get(notification.getId()).reelId(),
                        parents.get(notification.getId()).storyId(),
                        notification.getReadAt() != null,
                        notification.getCreatedAt()))
                .toList();
    }

    public List<GroupedNotificationResponse> toGroupedResponses(List<GroupRow> rows, Map<UUID, Notification> latest) {
        Map<UUID, List<UUID>> actorsByGroup = rows.stream().collect(Collectors.toMap(GroupRow::getLatestId,
                row -> firstActors(row.getActorIds())));
        Map<UUID, UserSummaryResponse> users = userMapper.summariesById(actorsByGroup.values().stream()
                .flatMap(List::stream)
                .toList());
        Map<UUID, Parents> parents = parentsOf(latest.values());
        return rows.stream()
                .map(row -> {
                    Notification notification = latest.get(row.getLatestId());
                    List<UserSummaryResponse> actors = actorsByGroup.get(row.getLatestId()).stream()
                            .map(users::get)
                            .filter(Objects::nonNull)
                            .toList();
                    return new GroupedNotificationResponse(
                            notification.getId(),
                            Enums.value(notification.getType()),
                            users.get(notification.getActorId()),
                            actors,
                            row.getActorCount(),
                            Enums.value(notification.getTargetType()),
                            notification.getTargetId(),
                            parents.get(notification.getId()).postId(),
                            parents.get(notification.getId()).reelId(),
                            parents.get(notification.getId()).storyId(),
                            !Boolean.TRUE.equals(row.getUnread()),
                            notification.getCreatedAt());
                })
                .toList();
    }

    private List<UUID> firstActors(String actorIds) {
        if (actorIds == null || actorIds.isBlank()) {
            return List.of();
        }
        return Arrays.stream(actorIds.split(","))
                .filter(id -> !id.isBlank())
                .map(UUID::fromString)
                .distinct()
                .limit(GROUP_PREVIEW)
                .toList();
    }
}
