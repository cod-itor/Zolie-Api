package com.example.zolieapi.repository;

import com.example.zolieapi.model.Comment;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

public interface CommentRepository extends JpaRepository<Comment, UUID> {

    interface ParentRow {

        UUID getId();

        UUID getPostId();

        UUID getReelId();
    }

    @Query(value = """
            select c.id as "id",
                   case when p.id is not null and p.deleted_at is null then p.id end as "postId",
                   case when r.id is not null and r.deleted_at is null then r.id end as "reelId"
            from comments c
            left join posts p on p.id = c.post_id
            left join reels r on r.id = c.reel_id
            where c.id in (:ids) and c.deleted_at is null
            """, nativeQuery = true)
    List<ParentRow> findParents(Collection<UUID> ids);

    String SEEN_BY_VIEWER = """
             (c.hidden_reason is null or c.author_id = :viewer
                or (c.hidden_reason = 'restricted' and cast(:owner as uuid) = cast(:viewer as uuid))) \
            """;

    String VISIBLE = " from comments c join users a on a.id = c.author_id where c.deleted_at is null and "
            + VisibilitySql.AUTHOR_ACTIVE + " and " + VisibilitySql.NOT_BLOCKED + " and " + SEEN_BY_VIEWER;

    String NEWEST_FIRST = " and (c.created_at, c.id) < (:time, :id) order by c.created_at desc, c.id desc limit :limit ";

    String OLDEST_FIRST = " and (c.created_at, c.id) > (:time, :id) order by c.created_at, c.id limit :limit ";

    String TOP_FIRST = """
             and c.created_at <= :asOf
            order by (c.like_count + (select count(*) from comments r
                        where r.parent_id = c.id and r.deleted_at is null and r.hidden_reason is null))
                     / power(greatest(extract(epoch from (cast(:asOf as timestamptz) - c.created_at)) / 3600, 0) + 2, 1.2)
                     desc, c.created_at desc, c.id desc
            offset :offset limit :limit
            """;

    @Query(value = "select c.*" + VISIBLE + " and c.post_id = :postId and c.parent_id is null and c.id <> :pinned "
            + NEWEST_FIRST, nativeQuery = true)
    List<Comment> findForPost(UUID postId, UUID viewer, UUID owner, UUID pinned, Instant time, UUID id, int limit);

    @Query(value = "select c.*" + VISIBLE + " and c.reel_id = :reelId and c.parent_id is null and c.id <> :pinned "
            + NEWEST_FIRST, nativeQuery = true)
    List<Comment> findForReel(UUID reelId, UUID viewer, UUID owner, UUID pinned, Instant time, UUID id, int limit);

    @Query(value = "select c.*" + VISIBLE + " and c.post_id = :postId and c.parent_id is null and c.id <> :pinned "
            + TOP_FIRST, nativeQuery = true)
    List<Comment> findTopForPost(UUID postId, UUID viewer, UUID owner, UUID pinned, Instant asOf, int offset, int limit);

    @Query(value = "select c.*" + VISIBLE + " and c.reel_id = :reelId and c.parent_id is null and c.id <> :pinned "
            + TOP_FIRST, nativeQuery = true)
    List<Comment> findTopForReel(UUID reelId, UUID viewer, UUID owner, UUID pinned, Instant asOf, int offset, int limit);

    @Query(value = "select c.*" + VISIBLE + " and c.parent_id = :parentId " + OLDEST_FIRST, nativeQuery = true)
    List<Comment> findReplies(UUID parentId, UUID viewer, UUID owner, Instant time, UUID id, int limit);

    @Query(value = "select c.*" + VISIBLE + " and c.id = :commentId", nativeQuery = true)
    Optional<Comment> findSeenBy(UUID commentId, UUID viewer, UUID owner);

    @Query(value = """
            select c.* from comments c join users a on a.id = c.author_id
            where c.deleted_at is null and c.post_id = :postId and c.hidden_reason = 'hidden_words' and
            """ + VisibilitySql.AUTHOR_ACTIVE + " and " + VisibilitySql.NOT_BLOCKED + NEWEST_FIRST, nativeQuery = true)
    List<Comment> findHiddenForPost(UUID postId, UUID viewer, Instant time, UUID id, int limit);

    @Query(value = """
            select c.* from comments c join users a on a.id = c.author_id
            where c.deleted_at is null and c.reel_id = :reelId and c.hidden_reason = 'hidden_words' and
            """ + VisibilitySql.AUTHOR_ACTIVE + " and " + VisibilitySql.NOT_BLOCKED + NEWEST_FIRST, nativeQuery = true)
    List<Comment> findHiddenForReel(UUID reelId, UUID viewer, Instant time, UUID id, int limit);

    @Query(value = """
            select c.parent_id as parentId, count(*) as total from comments c
            where c.parent_id in (:parentIds) and c.deleted_at is null and
            """ + SEEN_BY_VIEWER + " group by c.parent_id", nativeQuery = true)
    List<ReplyCountRow> countReplies(Collection<UUID> parentIds, UUID viewer, UUID owner);

    @Query(value = """
            select count(*) from comments
            where deleted_at is null and hidden_reason is null and (id = :commentId or parent_id = :commentId)
            """, nativeQuery = true)
    int countVisibleInThread(UUID commentId);

    @Modifying
    @Query(value = """
            update comments set deleted_at = now()
            where deleted_at is null and (id = :commentId or parent_id = :commentId)
            """, nativeQuery = true)
    int softDeleteWithReplies(UUID commentId);

    @Modifying
    @Query(value = "insert into comment_likes (comment_id, user_id) values (:commentId, :userId) on conflict do nothing",
            nativeQuery = true)
    int insertLike(UUID commentId, UUID userId);

    @Modifying
    @Query(value = "delete from comment_likes where comment_id = :commentId and user_id = :userId", nativeQuery = true)
    int deleteLike(UUID commentId, UUID userId);

    @Modifying
    @Query("update Comment c set c.likeCount = c.likeCount + :delta where c.id = :id")
    void addLikeCount(UUID id, int delta);

    @Query("select c.likeCount from Comment c where c.id = :id")
    int findLikeCount(UUID id);

    @Query(value = "select comment_id from comment_likes where user_id = :userId and comment_id in (:commentIds)",
            nativeQuery = true)
    List<UUID> findLikedIds(UUID userId, Collection<UUID> commentIds);

    /**
     * Per post, the most liked top-level comment that everyone can see (not deleted, not hidden or restricted, author
     * active and not blocked either way); ties go to the newest. Posts with comments off give no row.
     */
    @Query(value = """
            select p.id as postId, t.id as commentId, t.author_id as authorId, t.text as text,
                   t.like_count as likeCount, t.created_at as createdAt
            from posts p
            cross join lateral (
                select c.id, c.author_id, left(c.text, 200) as text, c.like_count, c.created_at
                from comments c join users a on a.id = c.author_id
                where c.post_id = p.id and c.parent_id is null and c.deleted_at is null and c.hidden_reason is null
                  and
            """ + VisibilitySql.AUTHOR_ACTIVE + " and " + VisibilitySql.NOT_BLOCKED + """
                order by c.like_count desc, c.created_at desc, c.id desc
                limit 1
            ) t
            where p.id in (:postIds) and p.comments_enabled
            """, nativeQuery = true)
    List<TopCommentRow> findTopPreviews(UUID viewer, Collection<UUID> postIds);

    interface TopCommentRow {

        UUID getPostId();

        UUID getCommentId();

        UUID getAuthorId();

        String getText();

        int getLikeCount();

        Instant getCreatedAt();
    }

    interface ReplyCountRow {

        UUID getParentId();

        long getTotal();
    }
}
