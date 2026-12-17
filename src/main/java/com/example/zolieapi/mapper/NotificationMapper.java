package com.example.zolieapi.mapper;

import com.example.zolieapi.common.Enums;
import com.example.zolieapi.dto.response.GroupedNotificationResponse;
import com.example.zolieapi.dto.response.NotificationResponse;
import com.example.zolieapi.dto.response.UserSummaryResponse;
import com.example.zolieapi.model.Notification;
import com.example.zolieapi.repository.NotificationRepository.GroupRow;
import java.util.Arrays;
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

    public NotificationResponse toResponse(Notification notification) {
        return toResponses(List.of(notification)).get(0);
    }

    public List<NotificationResponse> toResponses(List<Notification> notifications) {
        Map<UUID, UserSummaryResponse> actors = userMapper.summariesById(notifications.stream()
                .map(Notification::getActorId)
                .filter(Objects::nonNull)
                .toList());
        return notifications.stream()
                .map(notification -> new NotificationResponse(
                        notification.getId(),
                        Enums.value(notification.getType()),
                        actors.get(notification.getActorId()),
                        Enums.value(notification.getTargetType()),
                        notification.getTargetId(),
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
