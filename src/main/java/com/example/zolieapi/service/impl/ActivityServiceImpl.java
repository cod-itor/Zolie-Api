package com.example.zolieapi.service.impl;

import com.example.zolieapi.common.Cursor;
import com.example.zolieapi.common.CursorPage;
import com.example.zolieapi.dto.response.ActivityResponse;
import com.example.zolieapi.exception.ApiException;
import com.example.zolieapi.repository.ActivityRepository;
import com.example.zolieapi.repository.ActivityRepository.Row;
import com.example.zolieapi.service.ActivityService;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class ActivityServiceImpl implements ActivityService {

    private final ActivityRepository activityRepository;

    @Override
    @Transactional(readOnly = true)
    public CursorPage<ActivityResponse> list(UUID userId, String type, String cursor, Integer limit) {
        int size = CursorPage.limit(limit);
        Cursor from = Cursor.decode(cursor);
        String kind = type == null || type.isBlank() ? "likes" : type.trim().toLowerCase();
        List<Row> rows = switch (kind) {
            case "likes" -> activityRepository.findLikes(userId, from.time(), from.id(), size + 1);
            case "comments" -> activityRepository.findComments(userId, from.time(), from.id(), size + 1);
            case "reactions" -> activityRepository.findReactions(userId, from.time(), from.id(), size + 1);
            default -> throw ApiException.invalid("type must be one of: likes, comments, reactions");
        };
        return CursorPage.of(rows, size, row -> new Cursor(row.createdAt(), row.targetId()),
                page -> page.stream().map(this::toResponse).toList());
    }

    private ActivityResponse toResponse(Row row) {
        String link = row.postId() != null ? "/posts/" + row.postId() : "/reels/" + row.reelId();
        return new ActivityResponse(row.kind(), row.targetType(), row.targetId(), row.postId(), row.reelId(),
                row.commentId(), row.reaction(), row.text(), link, row.createdAt());
    }
}
