package com.example.zolieapi.repository;

import com.example.zolieapi.model.Post;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

public interface PostRepository extends JpaRepository<Post, UUID> {

    String VISIBLE = " from posts p join users a on a.id = p.author_id where p.deleted_at is null and "
            + VisibilitySql.CAN_SEE_POST;

    String PAGE = " and (p.created_at, p.id) < (:time, :id) order by p.created_at desc, p.id desc limit :limit ";

    String NOT_HIDDEN = " and not exists (select 1 from hidden_posts h where h.user_id = :viewer and h.post_id = p.id) ";

    @Query(value = "select p.*" + VISIBLE + NOT_HIDDEN + " and " + VisibilitySql.POSTS_NOT_MUTED + PAGE,
            nativeQuery = true)
    List<Post> findFeed(UUID viewer, Instant time, UUID id, int limit);

    @Query(value = "select p.*" + VISIBLE + " and p.author_id = :author " + PAGE, nativeQuery = true)
    List<Post> findByAuthor(UUID author, UUID viewer, Instant time, UUID id, int limit);

    @Query(value = "select p.*" + VISIBLE + " and p.id = :postId", nativeQuery = true)
    Optional<Post> findVisible(UUID postId, UUID viewer);

    @Query(value = "select p.id" + VISIBLE + " and p.id in (:postIds)", nativeQuery = true)
    List<UUID> findVisibleIds(Collection<UUID> postIds, UUID viewer);

    @Query(value = """
            select p.* from saved_posts s join posts p on p.id = s.post_id join users a on a.id = p.author_id
            where s.user_id = :viewer and p.deleted_at is null and
            """ + VisibilitySql.CAN_SEE_POST + PAGE, nativeQuery = true)
    List<Post> findSaved(UUID viewer, Instant time, UUID id, int limit);

    @Query(value = "select p.*" + VISIBLE + """
             and a.account_type = 'public' and p.visibility = 'public' and p.text ilike :pattern escape '\\'
            """ + PAGE, nativeQuery = true)
    List<Post> search(String pattern, UUID viewer, Instant time, UUID id, int limit);

    @Query(value = "select p.*" + VISIBLE + " and p.author_id = :author and p.pinned_at is not null "
            + "order by p.pinned_at desc limit 3", nativeQuery = true)
    List<Post> findPinned(UUID author, UUID viewer);

    @Query(value = "select count(*) from posts where author_id = :author and pinned_at is not null and deleted_at is null",
            nativeQuery = true)
    long countPinned(UUID author);

    @Query(value = "select p.*" + VISIBLE + """
             and a.account_type = 'public' and p.visibility = 'public'
             and exists (select 1 from post_hashtags ph join hashtags h on h.id = ph.hashtag_id
                 where ph.post_id = p.id and h.tag = :tag)
            """ + PAGE, nativeQuery = true)
    List<Post> findByHashtag(String tag, UUID viewer, Instant time, UUID id, int limit);

    @Modifying
    @Query(value = """
            insert into post_likes (post_id, user_id, reaction) values (:postId, :userId, :reaction)
            on conflict do nothing
            """, nativeQuery = true)
    int insertLike(UUID postId, UUID userId, String reaction);

    @Modifying
    @Query(value = "update post_likes set reaction = :reaction where post_id = :postId and user_id = :userId",
            nativeQuery = true)
    void updateReaction(UUID postId, UUID userId, String reaction);

    @Query(value = """
            select post_id as contentId, reaction as reaction from post_likes
            where user_id = :userId and post_id in (:postIds)
            """, nativeQuery = true)
    List<ReactionRow> findMyReactions(UUID userId, Collection<UUID> postIds);

    /**
     * Per post, the two most recent people the viewer follows (accepted only) who reacted. Never the viewer or the
     * post's author, and never someone blocked either way or whose account is not active.
     */
    @Query(value = """
            select ranked.post_id as postId, ranked.user_id as userId from (
                select l.post_id, l.user_id,
                       row_number() over (partition by l.post_id order by l.created_at desc, l.user_id) as rn
                from post_likes l
                join posts p on p.id = l.post_id
                join users a on a.id = l.user_id
                join follows f on f.follower_id = :viewer and f.followed_id = l.user_id and f.status = 'accepted'
                where l.post_id in (:postIds) and l.user_id <> :viewer and l.user_id <> p.author_id and
            """ + VisibilitySql.AUTHOR_ACTIVE + " and " + VisibilitySql.NOT_BLOCKED + """
            ) ranked
            where ranked.rn <= 2
            order by ranked.post_id, ranked.rn
            """, nativeQuery = true)
    List<FriendReactionRow> findFriendsWhoReacted(UUID viewer, Collection<UUID> postIds);

    interface FriendReactionRow {

        UUID getPostId();

        UUID getUserId();
    }

    @Query(value = """
            select post_id as contentId, reaction as reaction, count(*) as total from post_likes
            where post_id in (:postIds) group by post_id, reaction order by post_id, count(*) desc
            """, nativeQuery = true)
    List<ReactionCountRow> countReactions(Collection<UUID> postIds);

    @Modifying
    @Query(value = "insert into hidden_posts (user_id, post_id) values (:userId, :postId) on conflict do nothing",
            nativeQuery = true)
    void hide(UUID postId, UUID userId);

    @Modifying
    @Query(value = "delete from hidden_posts where user_id = :userId and post_id = :postId", nativeQuery = true)
    void unhide(UUID postId, UUID userId);

    @Modifying
    @Query(value = "delete from post_likes where post_id = :postId and user_id = :userId", nativeQuery = true)
    int deleteLike(UUID postId, UUID userId);

    @Modifying
    @Query(value = "insert into saved_posts (user_id, post_id) values (:userId, :postId) on conflict do nothing",
            nativeQuery = true)
    int insertSave(UUID postId, UUID userId);

    @Modifying
    @Query(value = "delete from saved_posts where post_id = :postId and user_id = :userId", nativeQuery = true)
    int deleteSave(UUID postId, UUID userId);

    @Modifying
    @Query(value = """
            delete from collection_items where post_id = :postId
              and collection_id in (select id from collections where user_id = :userId)
            """, nativeQuery = true)
    void removeFromCollections(UUID postId, UUID userId);

    @Query(value = "select post_id from saved_posts where user_id = :userId and post_id in (:postIds)", nativeQuery = true)
    List<UUID> findSavedIds(UUID userId, Collection<UUID> postIds);

    @Modifying(flushAutomatically = true)
    @Query(value = "update posts set deleted_at = now() where id = :id and deleted_at is null", nativeQuery = true)
    int softDelete(UUID id);

    @Modifying
    @Query("update Post p set p.likeCount = p.likeCount + :delta where p.id = :id")
    void addLikeCount(UUID id, int delta);

    @Modifying
    @Query("update Post p set p.commentCount = p.commentCount + :delta where p.id = :id")
    void addCommentCount(UUID id, int delta);

    @Modifying
    @Query("update Post p set p.shareCount = p.shareCount + 1 where p.id = :id")
    void addShare(UUID id);

    @Query("select p.likeCount from Post p where p.id = :id")
    int findLikeCount(UUID id);

    @Query("select p.shareCount from Post p where p.id = :id")
    int findShareCount(UUID id);

    @Query(value = """
            select l.user_id as userId, l.reaction as reaction from post_likes l join users a on a.id = l.user_id
            where l.post_id = :postId and (cast(:reaction as text) is null or l.reaction = :reaction) and
            """ + VisibilitySql.AUTHOR_ACTIVE + " and " + VisibilitySql.NOT_BLOCKED + """
              and a.id < :after order by a.id desc limit :limit
            """, nativeQuery = true)
    List<ReactorRow> findReactors(UUID postId, UUID viewer, String reaction, UUID after, int limit);

    @Query(value = """
            select l.post_id as contentId, l.reaction as reaction, count(*) as total
            from post_likes l join users a on a.id = l.user_id
            where l.post_id = :postId and
            """ + VisibilitySql.AUTHOR_ACTIVE + " and " + VisibilitySql.NOT_BLOCKED + """
            group by l.post_id, l.reaction order by count(*) desc, l.reaction
            """, nativeQuery = true)
    List<ReactionCountRow> countVisibleReactions(UUID postId, UUID viewer);

    @Query(value = "select pinned_comment_id from posts where id = :postId", nativeQuery = true)
    Optional<UUID> findPinnedCommentId(UUID postId);

    @Modifying
    @Query(value = "update posts set pinned_comment_id = :commentId where id = :postId", nativeQuery = true)
    void setPinnedComment(UUID postId, UUID commentId);

    @Modifying
    @Query(value = "update posts set pinned_comment_id = null where pinned_comment_id = :commentId", nativeQuery = true)
    void clearPinnedComment(UUID commentId);

    @Modifying
    @Query(value = "update posts set pinned_comment_id = null where id = :postId", nativeQuery = true)
    void unpinComment(UUID postId);

    interface ReactorRow {

        UUID getUserId();

        String getReaction();
    }

    interface ReactionRow {

        UUID getContentId();

        String getReaction();
    }

    interface ReactionCountRow {

        UUID getContentId();

        String getReaction();

        long getTotal();
    }

    @Modifying
    @Query(value = "delete from media_assets where id in (select media_id from post_media where post_id = :postId)",
            nativeQuery = true)
    void deleteMedia(UUID postId);
}
