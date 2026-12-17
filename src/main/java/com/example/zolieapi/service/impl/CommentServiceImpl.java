package com.example.zolieapi.service.impl;

import com.example.zolieapi.common.Cursor;
import com.example.zolieapi.common.CursorPage;
import com.example.zolieapi.common.Texts;
import com.example.zolieapi.dto.request.CommentRequest;
import com.example.zolieapi.dto.response.CommentResponse;
import com.example.zolieapi.dto.response.LikeResponse;
import com.example.zolieapi.dto.response.UserSummaryResponse;
import com.example.zolieapi.exception.ApiException;
import com.example.zolieapi.mapper.UserMapper;
import com.example.zolieapi.model.Comment;
import com.example.zolieapi.model.Post;
import com.example.zolieapi.model.Reel;
import com.example.zolieapi.model.enums.NotificationTarget;
import com.example.zolieapi.model.enums.NotificationType;
import com.example.zolieapi.repository.CommentRepository;
import com.example.zolieapi.repository.CommentRepository.ReplyCountRow;
import com.example.zolieapi.repository.PostRepository;
import com.example.zolieapi.repository.ReelRepository;
import com.example.zolieapi.repository.RestrictionRepository;
import com.example.zolieapi.security.RateLimiter;
import com.example.zolieapi.service.CommentService;
import com.example.zolieapi.service.HiddenWordsService;
import com.example.zolieapi.service.MentionService;
import com.example.zolieapi.service.NotificationService;
import com.example.zolieapi.service.VisibilityService;
import com.example.zolieapi.service.event.CommentApprovedEvent;
import com.example.zolieapi.service.event.CommentCreatedEvent;
import com.example.zolieapi.service.event.CommentEditedEvent;
import com.example.zolieapi.service.event.CommentPinChangedEvent;
import com.example.zolieapi.service.event.ContentStatsEvent;
import java.time.Duration;
import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class CommentServiceImpl implements CommentService {

    private static final int MAX_TEXT = 1000;
    private static final int MAX_TOP_OFFSET = 10_000;
    private static final String HIDDEN_WORDS = "hidden_words";
    private static final String RESTRICTED = "restricted";
    private static final UUID NONE = new UUID(0L, 0L);

    private final CommentRepository commentRepository;
    private final PostRepository postRepository;
    private final ReelRepository reelRepository;
    private final RestrictionRepository restrictionRepository;
    private final MentionService mentionService;
    private final NotificationService notificationService;
    private final HiddenWordsService hiddenWordsService;
    private final VisibilityService visibilityService;
    private final RateLimiter rateLimiter;
    private final ApplicationEventPublisher eventPublisher;
    private final UserMapper userMapper;

    @Override
    @Transactional(readOnly = true)
    public CursorPage<CommentResponse> listForPost(UUID viewerId, UUID postId, String sort, String cursor,
                                                   Integer limit) {
        UUID ownerId = requirePostAuthor(viewerId, postId);
        UUID pinnedId = postRepository.findPinnedCommentId(postId).orElse(null);
        UUID pinnedKey = pinnedId == null ? NONE : pinnedId;
        int size = CursorPage.limit(limit);
        if (isTop(sort)) {
            TopCursor from = TopCursor.decode(cursor);
            return topPage(viewerId, ownerId, pinnedId, cursor, from, size, commentRepository.findTopForPost(
                    postId, viewerId, ownerId, pinnedKey, from.asOf(), from.offset(), size + 1));
        }
        Cursor from = Cursor.decode(cursor);
        return newestPage(viewerId, ownerId, pinnedId, cursor, size, commentRepository.findForPost(
                postId, viewerId, ownerId, pinnedKey, from.time(), from.id(), size + 1));
    }

    @Override
    @Transactional(readOnly = true)
    public CursorPage<CommentResponse> listForReel(UUID viewerId, UUID reelId, String sort, String cursor,
                                                   Integer limit) {
        UUID ownerId = requireReelAuthor(viewerId, reelId);
        UUID pinnedId = reelRepository.findPinnedCommentId(reelId).orElse(null);
        UUID pinnedKey = pinnedId == null ? NONE : pinnedId;
        int size = CursorPage.limit(limit);
        if (isTop(sort)) {
            TopCursor from = TopCursor.decode(cursor);
            return topPage(viewerId, ownerId, pinnedId, cursor, from, size, commentRepository.findTopForReel(
                    reelId, viewerId, ownerId, pinnedKey, from.asOf(), from.offset(), size + 1));
        }
        Cursor from = Cursor.decode(cursor);
        return newestPage(viewerId, ownerId, pinnedId, cursor, size, commentRepository.findForReel(
                reelId, viewerId, ownerId, pinnedKey, from.time(), from.id(), size + 1));
    }

    @Override
    @Transactional(readOnly = true)
    public CursorPage<CommentResponse> listReplies(UUID viewerId, UUID commentId, String cursor, Integer limit) {
        Comment parent = requireComment(commentId);
        UUID ownerId = requireContentAuthor(viewerId, parent);
        requireSeen(viewerId, ownerId, commentId);
        int size = CursorPage.limit(limit);
        Cursor from = Cursor.decodeAscending(cursor);
        return CursorPage.of(commentRepository.findReplies(commentId, viewerId, ownerId, from.time(), from.id(), size + 1),
                size, comment -> new Cursor(comment.getCreatedAt(), comment.getId()),
                page -> toResponses(viewerId, ownerId, null, page));
    }

    @Override
    @Transactional(readOnly = true)
    public CursorPage<CommentResponse> listHiddenForPost(UUID userId, UUID postId, String cursor, Integer limit) {
        requireOwner(userId, requirePostAuthor(userId, postId));
        int size = CursorPage.limit(limit);
        Cursor from = Cursor.decode(cursor);
        return CursorPage.of(commentRepository.findHiddenForPost(postId, userId, from.time(), from.id(), size + 1),
                size, comment -> new Cursor(comment.getCreatedAt(), comment.getId()),
                page -> toResponses(userId, userId, null, page));
    }

    @Override
    @Transactional(readOnly = true)
    public CursorPage<CommentResponse> listHiddenForReel(UUID userId, UUID reelId, String cursor, Integer limit) {
        requireOwner(userId, requireReelAuthor(userId, reelId));
        int size = CursorPage.limit(limit);
        Cursor from = Cursor.decode(cursor);
        return CursorPage.of(commentRepository.findHiddenForReel(reelId, userId, from.time(), from.id(), size + 1),
                size, comment -> new Cursor(comment.getCreatedAt(), comment.getId()),
                page -> toResponses(userId, userId, null, page));
    }

    @Override
    @Transactional
    public CommentResponse addToPost(UUID userId, UUID postId, CommentRequest request) {
        Post post = postRepository.findVisible(postId, userId).orElseThrow(ApiException::notFound);
        requireCommentsEnabled(post.isCommentsEnabled());
        UUID ownerId = post.getAuthorId();
        Comment comment = save(userId, ownerId, Comment.builder().postId(postId), request);
        if (comment.getHiddenReason() == null) {
            postRepository.addCommentCount(postId, 1);
            notifyAndMention(userId, ownerId, comment, NotificationTarget.POST, postId);
            publishCreated(comment);
        }
        return toResponses(userId, ownerId, null, List.of(comment)).get(0);
    }

    @Override
    @Transactional
    public CommentResponse addToReel(UUID userId, UUID reelId, CommentRequest request) {
        Reel reel = reelRepository.findVisible(reelId, userId).orElseThrow(ApiException::notFound);
        requireCommentsEnabled(reel.isCommentsEnabled());
        UUID ownerId = reel.getAuthorId();
        Comment comment = save(userId, ownerId, Comment.builder().reelId(reelId), request);
        if (comment.getHiddenReason() == null) {
            reelRepository.addCommentCount(reelId, 1);
            notifyAndMention(userId, ownerId, comment, NotificationTarget.REEL, reelId);
            publishCreated(comment);
        }
        return toResponses(userId, ownerId, null, List.of(comment)).get(0);
    }

    @Override
    @Transactional
    public CommentResponse edit(UUID userId, UUID commentId, String text) {
        Comment comment = requireComment(commentId);
        if (!comment.getAuthorId().equals(userId)) {
            throw ApiException.forbidden();
        }
        UUID ownerId = requireContentAuthor(userId, comment);
        rateLimiter.check("comment-edit", userId, 30, Duration.ofHours(1));
        String cleaned = Texts.required(text, MAX_TEXT, "text");
        if (!cleaned.equals(comment.getText())) {
            comment.setText(cleaned);
            comment.setEditedAt(Instant.now());
            if (!RESTRICTED.equals(comment.getHiddenReason()) && !userId.equals(ownerId)) {
                changeHiddenReason(comment, hiddenWordsService.isHiddenFor(ownerId, cleaned) ? HIDDEN_WORDS : null);
            }
            commentRepository.saveAndFlush(comment);
            if (comment.getHiddenReason() == null) {
                mentionService.replaceForComment(userId, commentId, cleaned);
            }
            eventPublisher.publishEvent(new CommentEditedEvent(commentId, comment.getPostId(), comment.getReelId(), userId));
        }
        return toResponses(userId, ownerId, pinnedIdOf(comment), List.of(comment)).get(0);
    }

    @Override
    @Transactional
    public CommentResponse approve(UUID userId, UUID commentId) {
        Comment comment = requireComment(commentId);
        UUID ownerId = requireContentAuthor(userId, comment);
        requireOwner(userId, ownerId);
        if (visibilityService.isBlockedBetween(userId, comment.getAuthorId())) {
            throw ApiException.notFound();
        }
        if (comment.getHiddenReason() != null) {
            changeHiddenReason(comment, null);
            commentRepository.saveAndFlush(comment);
            mentionService.replaceForComment(comment.getAuthorId(), commentId, comment.getText());
            publishCreated(comment);
            eventPublisher.publishEvent(new CommentApprovedEvent(commentId, comment.getPostId(), comment.getReelId(),
                    userId));
        }
        return toResponses(userId, ownerId, pinnedIdOf(comment), List.of(comment)).get(0);
    }

    @Override
    @Transactional
    public CommentResponse pinOnPost(UUID userId, UUID postId, UUID commentId) {
        requireOwner(userId, requirePostAuthor(userId, postId));
        Comment comment = requirePinnable(userId, commentId);
        if (!postId.equals(comment.getPostId())) {
            throw ApiException.rule("Only a visible top-level comment on this post can be pinned.");
        }
        postRepository.setPinnedComment(postId, commentId);
        eventPublisher.publishEvent(new CommentPinChangedEvent(postId, null, commentId, userId));
        return toResponses(userId, userId, commentId, List.of(comment)).get(0);
    }

    @Override
    @Transactional
    public void unpinOnPost(UUID userId, UUID postId) {
        requireOwner(userId, requirePostAuthor(userId, postId));
        postRepository.unpinComment(postId);
        eventPublisher.publishEvent(new CommentPinChangedEvent(postId, null, null, userId));
    }

    @Override
    @Transactional
    public CommentResponse pinOnReel(UUID userId, UUID reelId, UUID commentId) {
        requireOwner(userId, requireReelAuthor(userId, reelId));
        Comment comment = requirePinnable(userId, commentId);
        if (!reelId.equals(comment.getReelId())) {
            throw ApiException.rule("Only a visible top-level comment on this Reel can be pinned.");
        }
        reelRepository.setPinnedComment(reelId, commentId);
        eventPublisher.publishEvent(new CommentPinChangedEvent(null, reelId, commentId, userId));
        return toResponses(userId, userId, commentId, List.of(comment)).get(0);
    }

    @Override
    @Transactional
    public void unpinOnReel(UUID userId, UUID reelId) {
        requireOwner(userId, requireReelAuthor(userId, reelId));
        reelRepository.unpinComment(reelId);
        eventPublisher.publishEvent(new CommentPinChangedEvent(null, reelId, null, userId));
    }

    @Override
    @Transactional
    public void delete(UUID userId, UUID commentId) {
        Comment comment = requireComment(commentId);
        if (!comment.getAuthorId().equals(userId) && !requireContentAuthor(userId, comment).equals(userId)) {
            throw ApiException.forbidden();
        }
        int visible = commentRepository.countVisibleInThread(commentId);
        commentRepository.softDeleteWithReplies(commentId);
        if (comment.getPostId() != null) {
            postRepository.addCommentCount(comment.getPostId(), -visible);
            postRepository.clearPinnedComment(commentId);
        } else {
            reelRepository.addCommentCount(comment.getReelId(), -visible);
            reelRepository.clearPinnedComment(commentId);
        }
        publishStats(comment);
    }

    @Override
    @Transactional
    public LikeResponse like(UUID userId, UUID commentId) {
        rateLimiter.check("like", userId, 120, Duration.ofMinutes(1));
        Comment comment = requireComment(commentId);
        requireSeen(userId, requireContentAuthor(userId, comment), commentId);
        if (commentRepository.insertLike(commentId, userId) == 1) {
            commentRepository.addLikeCount(commentId, 1);
            notificationService.send(comment.getAuthorId(), userId, NotificationType.COMMENT_LIKE,
                    NotificationTarget.COMMENT, commentId);
        }
        return new LikeResponse(true, null, commentRepository.findLikeCount(commentId));
    }

    @Override
    @Transactional
    public LikeResponse unlike(UUID userId, UUID commentId) {
        Comment comment = requireComment(commentId);
        if (commentRepository.deleteLike(commentId, userId) == 1) {
            commentRepository.addLikeCount(commentId, -1);
        }
        boolean visible = comment.getPostId() != null
                ? postRepository.findVisible(comment.getPostId(), userId).isPresent()
                : reelRepository.findVisible(comment.getReelId(), userId).isPresent();
        return new LikeResponse(false, null, visible ? commentRepository.findLikeCount(commentId) : 0);
    }

    private boolean isTop(String sort) {
        if (sort == null || sort.isBlank() || sort.equalsIgnoreCase("newest")) {
            return false;
        }
        if (sort.equalsIgnoreCase("top")) {
            return true;
        }
        throw ApiException.invalid("sort must be one of: top, newest");
    }

    private CursorPage<CommentResponse> newestPage(UUID viewerId, UUID ownerId, UUID pinnedId, String cursor, int size,
                                                   List<Comment> rows) {
        List<Comment> pinned = pinnedFirst(viewerId, ownerId, pinnedId, cursor);
        return CursorPage.of(rows, size, comment -> new Cursor(comment.getCreatedAt(), comment.getId()),
                page -> toResponses(viewerId, ownerId, pinnedId, Stream.concat(pinned.stream(), page.stream()).toList()));
    }

    private CursorPage<CommentResponse> topPage(UUID viewerId, UUID ownerId, UUID pinnedId, String cursor,
                                                TopCursor from, int size, List<Comment> rows) {
        List<Comment> pinned = pinnedFirst(viewerId, ownerId, pinnedId, cursor);
        boolean hasMore = rows.size() > size;
        List<Comment> page = hasMore ? rows.subList(0, size) : rows;
        String next = hasMore ? new TopCursor(from.asOf(), from.offset() + size).encode() : null;
        return new CursorPage<>(
                toResponses(viewerId, ownerId, pinnedId, Stream.concat(pinned.stream(), page.stream()).toList()), next);
    }

    private List<Comment> pinnedFirst(UUID viewerId, UUID ownerId, UUID pinnedId, String cursor) {
        boolean firstPage = cursor == null || cursor.isBlank();
        if (!firstPage || pinnedId == null) {
            return List.of();
        }
        return commentRepository.findSeenBy(pinnedId, viewerId, ownerId).stream().toList();
    }

    private void requireCommentsEnabled(boolean enabled) {
        if (!enabled) {
            throw ApiException.rule("Comments are turned off.");
        }
    }

    private Comment save(UUID userId, UUID ownerId, Comment.CommentBuilder builder, CommentRequest request) {
        rateLimiter.check("comment", userId, 30, Duration.ofMinutes(1));
        String text = Texts.required(request.text(), MAX_TEXT, "text");
        Comment draft = builder.authorId(userId).text(text).build();
        if (request.parentId() != null) {
            draft.setParentId(resolveParent(draft, ownerId, request.parentId()));
        }
        draft.setHiddenReason(reviewReason(userId, ownerId, text));
        return commentRepository.save(draft);
    }

    private String reviewReason(UUID authorId, UUID ownerId, String text) {
        if (authorId.equals(ownerId)) {
            return null;
        }
        if (restrictionRepository.isRestricted(ownerId, authorId)) {
            return RESTRICTED;
        }
        return hiddenWordsService.isHiddenFor(ownerId, text) ? HIDDEN_WORDS : null;
    }

    private void changeHiddenReason(Comment comment, String reason) {
        boolean wasVisible = comment.getHiddenReason() == null;
        comment.setHiddenReason(reason);
        boolean visible = reason == null;
        if (wasVisible == visible) {
            return;
        }
        int delta = visible ? 1 : -1;
        if (comment.getPostId() != null) {
            postRepository.addCommentCount(comment.getPostId(), delta);
        } else {
            reelRepository.addCommentCount(comment.getReelId(), delta);
        }
        publishStats(comment);
    }

    private void publishCreated(Comment comment) {
        boolean post = comment.getPostId() != null;
        eventPublisher.publishEvent(new CommentCreatedEvent(post ? ContentStatsEvent.POST : ContentStatsEvent.REEL,
                post ? comment.getPostId() : comment.getReelId(), comment.getId(), comment.getParentId(),
                comment.getAuthorId()));
        publishStats(comment);
    }

    private void publishStats(Comment comment) {
        eventPublisher.publishEvent(comment.getPostId() != null
                ? new ContentStatsEvent(ContentStatsEvent.POST, comment.getPostId())
                : new ContentStatsEvent(ContentStatsEvent.REEL, comment.getReelId()));
    }

    private UUID resolveParent(Comment draft, UUID ownerId, UUID parentId) {
        Comment parent = requireComment(parentId);
        boolean sameContent = Objects.equals(parent.getPostId(), draft.getPostId())
                && Objects.equals(parent.getReelId(), draft.getReelId());
        if (!sameContent) {
            throw ApiException.rule("The parent comment belongs to different content.");
        }
        requireSeen(draft.getAuthorId(), ownerId, parentId);
        return parent.getParentId() != null ? parent.getParentId() : parent.getId();
    }

    private void notifyAndMention(UUID userId, UUID contentAuthorId, Comment comment, NotificationTarget target,
                                  UUID targetId) {
        notificationService.send(contentAuthorId, userId, NotificationType.COMMENT, target, targetId);
        if (comment.getParentId() != null) {
            UUID parentAuthorId = requireComment(comment.getParentId()).getAuthorId();
            if (!parentAuthorId.equals(contentAuthorId)) {
                notificationService.send(parentAuthorId, userId, NotificationType.COMMENT, target, targetId);
            }
        }
        commentRepository.flush();
        mentionService.mention(userId, comment.getText(), null, NotificationTarget.COMMENT, comment.getId());
    }

    private Comment requirePinnable(UUID userId, UUID commentId) {
        Comment comment = requireComment(commentId);
        if (visibilityService.isBlockedBetween(userId, comment.getAuthorId())) {
            throw ApiException.notFound();
        }
        if (comment.getParentId() != null || comment.getHiddenReason() != null) {
            throw ApiException.rule("Only a visible top-level comment can be pinned.");
        }
        return comment;
    }

    private void requireSeen(UUID viewerId, UUID ownerId, UUID commentId) {
        if (commentRepository.findSeenBy(commentId, viewerId, ownerId).isEmpty()) {
            throw ApiException.notFound();
        }
    }

    private void requireOwner(UUID userId, UUID ownerId) {
        if (!ownerId.equals(userId)) {
            throw ApiException.forbidden();
        }
    }

    private UUID pinnedIdOf(Comment comment) {
        return comment.getPostId() != null
                ? postRepository.findPinnedCommentId(comment.getPostId()).orElse(null)
                : reelRepository.findPinnedCommentId(comment.getReelId()).orElse(null);
    }

    private UUID requireContentAuthor(UUID viewerId, Comment comment) {
        return comment.getPostId() != null
                ? requirePostAuthor(viewerId, comment.getPostId())
                : requireReelAuthor(viewerId, comment.getReelId());
    }

    private UUID requirePostAuthor(UUID viewerId, UUID postId) {
        return postRepository.findVisible(postId, viewerId).orElseThrow(ApiException::notFound).getAuthorId();
    }

    private UUID requireReelAuthor(UUID viewerId, UUID reelId) {
        return reelRepository.findVisible(reelId, viewerId).orElseThrow(ApiException::notFound).getAuthorId();
    }

    private Comment requireComment(UUID commentId) {
        return commentRepository.findById(commentId)
                .filter(comment -> comment.getDeletedAt() == null)
                .orElseThrow(ApiException::notFound);
    }

    private List<CommentResponse> toResponses(UUID viewerId, UUID ownerId, UUID pinnedId, List<Comment> comments) {
        if (comments.isEmpty()) {
            return List.of();
        }
        List<UUID> commentIds = comments.stream().map(Comment::getId).toList();
        Map<UUID, UserSummaryResponse> authors = userMapper.summariesById(comments.stream().map(Comment::getAuthorId).toList());
        Map<UUID, Long> replyCounts = commentRepository.countReplies(commentIds, viewerId, ownerId).stream()
                .collect(Collectors.toMap(ReplyCountRow::getParentId, ReplyCountRow::getTotal));
        Set<UUID> liked = new HashSet<>(commentRepository.findLikedIds(viewerId, commentIds));
        boolean owner = viewerId.equals(ownerId);
        return comments.stream()
                .map(comment -> new CommentResponse(
                        comment.getId(),
                        authors.get(comment.getAuthorId()),
                        comment.getText(),
                        comment.getParentId(),
                        replyCounts.getOrDefault(comment.getId(), 0L),
                        comment.getLikeCount(),
                        liked.contains(comment.getId()),
                        comment.getAuthorId().equals(viewerId),
                        comment.getAuthorId().equals(ownerId),
                        comment.getCreatedAt(),
                        comment.getEditedAt() != null,
                        comment.getEditedAt(),
                        comment.getId().equals(pinnedId),
                        owner ? reviewStatus(comment.getHiddenReason()) : null))
                .toList();
    }

    private String reviewStatus(String hiddenReason) {
        if (hiddenReason == null) {
            return null;
        }
        return RESTRICTED.equals(hiddenReason) ? "pending_approval" : "hidden";
    }

    private record TopCursor(Instant asOf, int offset) {

        static TopCursor decode(String encoded) {
            if (encoded == null || encoded.isBlank()) {
                return new TopCursor(Instant.now(), 0);
            }
            Cursor cursor = Cursor.decode(encoded);
            long offset = cursor.id().getLeastSignificantBits();
            if (cursor.id().getMostSignificantBits() != 0 || offset < 0 || offset > MAX_TOP_OFFSET) {
                throw ApiException.invalid("cursor is not valid");
            }
            return new TopCursor(cursor.time(), (int) offset);
        }

        String encode() {
            return new Cursor(asOf, new UUID(0L, offset)).encode();
        }
    }
}
