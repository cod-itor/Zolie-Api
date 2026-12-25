package com.example.zolieapi.repository;

import com.example.zolieapi.model.Story;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

public interface StoryRepository extends JpaRepository<Story, UUID> {

    String VISIBLE = " from stories s join users a on a.id = s.author_id where " + VisibilitySql.CAN_SEE_STORY;

    String IN_A_HIGHLIGHT = " exists (select 1 from highlight_stories hs where hs.story_id = s.id) ";

    @Query(value = "select s.*" + VISIBLE + " and s.author_id = :author order by s.created_at, s.id", nativeQuery = true)
    List<Story> findActiveByAuthor(UUID author, UUID viewer);

    @Query(value = "select s.*" + VISIBLE + " and s.id = :storyId", nativeQuery = true)
    Optional<Story> findVisible(UUID storyId, UUID viewer);

    @Query(value = "select s.* from stories s join users a on a.id = s.author_id where s.id = :storyId and "
            + VisibilitySql.CAN_SEE_STORY_CONTENT + " and (s.expires_at > now() or " + IN_A_HIGHLIGHT + ")",
            nativeQuery = true)
    Optional<Story> findInteractable(UUID storyId, UUID viewer);

    @Query(value = """
            select s.* from highlight_stories hs
            join stories s on s.id = hs.story_id
            join users a on a.id = s.author_id
            where hs.highlight_id = :highlightId and
            """ + VisibilitySql.CAN_SEE_STORY_CONTENT + " order by s.created_at, s.id", nativeQuery = true)
    List<Story> findInHighlight(UUID highlightId, UUID viewer);

    @Query(value = "select s.* from stories s where s.id = :storyId and s.author_id = :author", nativeQuery = true)
    Optional<Story> findOwn(UUID storyId, UUID author);

    @Query(value = """
            select s.* from stories s
            where s.author_id = :author and s.expires_at <= now() and (s.created_at, s.id) < (:time, :id)
            order by s.created_at desc, s.id desc limit :limit
            """, nativeQuery = true)
    List<Story> findArchive(UUID author, Instant time, UUID id, int limit);

    @Query(value = """
            select s.author_id as userId, count(*) as storyCount,
                   bool_or(v.story_id is null and s.author_id <> :viewer) as hasUnseen,
                   bool_or(s.audience = 'close_friends') as closeFriends
            from stories s
            join users a on a.id = s.author_id
            left join story_views v on v.story_id = s.id and v.viewer_id = :viewer
            where
            """ + VisibilitySql.CAN_SEE_STORY + " and (a.id = :viewer or " + VisibilitySql.FOLLOWS_AUTHOR + ")"
            + " and " + VisibilitySql.STORIES_NOT_MUTED + """
            group by s.author_id
            order by (s.author_id = :viewer) desc, bool_or(v.story_id is null) desc, max(s.created_at) desc
            limit 100
            """, nativeQuery = true)
    List<RingRow> findRings(UUID viewer);

    @Query(value = "select story_id from story_views where viewer_id = :viewer and story_id in (:storyIds)",
            nativeQuery = true)
    List<UUID> findSeenIds(UUID viewer, Collection<UUID> storyIds);

    @Modifying
    @Query(value = "insert into story_views (story_id, viewer_id) values (:storyId, :viewer) on conflict do nothing",
            nativeQuery = true)
    int insertView(UUID storyId, UUID viewer);

    @Modifying(flushAutomatically = true)
    @Query(value = "delete from stories where id = :id", nativeQuery = true)
    int deleteQuietly(UUID id);

    @Modifying
    @Query("update Story s set s.viewCount = s.viewCount + 1 where s.id = :id")
    void addView(UUID id);

    @Query(value = """
            select s.* from stories s join users a on a.id = s.author_id
            where s.expires_at <= now() and (a.status = 'deleted' or a.deleted_at is not null)
            limit :limit
            """, nativeQuery = true)
    List<Story> findExpiredOfClosedAccounts(int limit);

    @Query(value = """
            select reaction as reaction, message_id as messageId from story_reactions
            where story_id = :storyId and user_id = :userId
            """, nativeQuery = true)
    Optional<ReactionRow> findReaction(UUID storyId, UUID userId);

    @Query(value = """
            select story_id as storyId, reaction as reaction from story_reactions
            where user_id = :userId and story_id in (:storyIds)
            """, nativeQuery = true)
    List<MyReactionRow> findMyReactions(UUID userId, Collection<UUID> storyIds);

    @Modifying
    @Query(value = """
            insert into story_reactions (story_id, user_id, reaction, message_id)
            values (:storyId, :userId, :reaction, :messageId)
            on conflict (story_id, user_id)
            do update set reaction = excluded.reaction, message_id = excluded.message_id, updated_at = now()
            """, nativeQuery = true)
    void upsertReaction(UUID storyId, UUID userId, String reaction, UUID messageId);

    @Modifying
    @Query(value = "delete from story_reactions where story_id = :storyId and user_id = :userId", nativeQuery = true)
    int deleteReaction(UUID storyId, UUID userId);

    @Query(value = "select 1 from (select pg_advisory_xact_lock(hashtextextended(:key, 0))) locked",
            nativeQuery = true)
    Integer lock(String key);

    /**
     * For the authors of a page of posts: one row per author who has an unexpired story the viewer may see (and has
     * not muted). The viewer's own stories never count as unseen.
     */
    @Query(value = """
            select s.author_id as authorId,
                   bool_or(v.story_id is null and s.author_id <> :viewer) as hasUnseen
            from stories s
            join users a on a.id = s.author_id
            left join story_views v on v.story_id = s.id and v.viewer_id = :viewer
            where s.author_id in (:authorIds) and
            """ + VisibilitySql.CAN_SEE_STORY + " and " + VisibilitySql.STORIES_NOT_MUTED + """
            group by s.author_id
            """, nativeQuery = true)
    List<StoryFlagRow> findStoryFlags(UUID viewer, Collection<UUID> authorIds);

    interface StoryFlagRow {

        UUID getAuthorId();

        Boolean getHasUnseen();
    }

    /**
     * For each ring author, the story the Home card shows: the oldest one the viewer has not seen yet, or the newest
     * when all are seen (the viewer's own stories always count as seen). Same visibility as {@link #findRings}.
     */
    @Query(value = """
            select distinct on (s.author_id)
                   s.id as storyId, s.author_id as authorId, s.created_at as createdAt, s.media_id as mediaId,
                   left(s.text_content, 80) as textContent, s.text_background as textBackground,
                   s.shared_post_id as sharedPostId, s.shared_reel_id as sharedReelId
            from stories s
            join users a on a.id = s.author_id
            left join story_views v on v.story_id = s.id and v.viewer_id = :viewer
            where s.author_id in (:authorIds) and
            """ + VisibilitySql.CAN_SEE_STORY + " and (a.id = :viewer or " + VisibilitySql.FOLLOWS_AUTHOR + ")"
            + " and " + VisibilitySql.STORIES_NOT_MUTED + """
            order by s.author_id,
                     (v.story_id is null and s.author_id <> :viewer) desc,
                     case when v.story_id is null and s.author_id <> :viewer then s.created_at end asc nulls last,
                     s.created_at desc, s.id desc
            """, nativeQuery = true)
    List<PreviewStoryRow> findPreviewStories(UUID viewer, Collection<UUID> authorIds);

    interface PreviewStoryRow {

        UUID getStoryId();

        UUID getAuthorId();

        Instant getCreatedAt();

        UUID getMediaId();

        String getTextContent();

        String getTextBackground();

        UUID getSharedPostId();

        UUID getSharedReelId();
    }

    interface RingRow {

        UUID getUserId();

        long getStoryCount();

        Boolean getHasUnseen();

        Boolean getCloseFriends();
    }

    interface ReactionRow {

        String getReaction();

        UUID getMessageId();
    }

    interface MyReactionRow {

        UUID getStoryId();

        String getReaction();
    }
}
