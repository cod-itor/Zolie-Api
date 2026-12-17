package com.example.zolieapi.service;

import com.example.zolieapi.common.CursorPage;
import com.example.zolieapi.dto.request.CommentRequest;
import com.example.zolieapi.dto.response.CommentResponse;
import com.example.zolieapi.dto.response.LikeResponse;
import java.util.UUID;

public interface CommentService {

    CursorPage<CommentResponse> listForPost(UUID viewerId, UUID postId, String sort, String cursor, Integer limit);

    CursorPage<CommentResponse> listForReel(UUID viewerId, UUID reelId, String sort, String cursor, Integer limit);

    CursorPage<CommentResponse> listReplies(UUID viewerId, UUID commentId, String cursor, Integer limit);

    CursorPage<CommentResponse> listHiddenForPost(UUID userId, UUID postId, String cursor, Integer limit);

    CursorPage<CommentResponse> listHiddenForReel(UUID userId, UUID reelId, String cursor, Integer limit);

    CommentResponse addToPost(UUID userId, UUID postId, CommentRequest request);

    CommentResponse addToReel(UUID userId, UUID reelId, CommentRequest request);

    CommentResponse edit(UUID userId, UUID commentId, String text);

    CommentResponse approve(UUID userId, UUID commentId);

    CommentResponse pinOnPost(UUID userId, UUID postId, UUID commentId);

    void unpinOnPost(UUID userId, UUID postId);

    CommentResponse pinOnReel(UUID userId, UUID reelId, UUID commentId);

    void unpinOnReel(UUID userId, UUID reelId);

    void delete(UUID userId, UUID commentId);

    LikeResponse like(UUID userId, UUID commentId);

    LikeResponse unlike(UUID userId, UUID commentId);
}
