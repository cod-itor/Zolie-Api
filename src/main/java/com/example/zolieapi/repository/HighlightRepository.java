package com.example.zolieapi.repository;

import com.example.zolieapi.model.Highlight;
import java.util.Collection;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

public interface HighlightRepository extends JpaRepository<Highlight, UUID> {

    List<Highlight> findByOwnerIdOrderByUpdatedAtDescIdDesc(UUID ownerId);

    long countByOwnerId(UUID ownerId);

    @Modifying
    @Query(value = """
            insert into highlight_stories (highlight_id, story_id) values (:highlightId, :storyId)
            on conflict do nothing
            """, nativeQuery = true)
    int insertStory(UUID highlightId, UUID storyId);

    @Modifying
    @Query(value = "delete from highlight_stories where highlight_id = :highlightId and story_id = :storyId",
            nativeQuery = true)
    int deleteStory(UUID highlightId, UUID storyId);

    @Query(value = "select count(*) from highlight_stories where highlight_id = :highlightId", nativeQuery = true)
    long countStories(UUID highlightId);

    @Modifying
    @Query(value = "update highlights set updated_at = now() where id = :highlightId", nativeQuery = true)
    void touch(UUID highlightId);

    @Query(value = """
            select hs.highlight_id as highlightId, count(*) as total,
                   (array_agg(s.media_id order by s.created_at, s.id) filter (where s.media_id is not null))[1] as firstMediaId,
                   (array_agg(s.media_id) filter (where s.id = h.cover_story_id))[1] as coverStoryMediaId
            from highlights h
            join highlight_stories hs on hs.highlight_id = h.id
            join stories s on s.id = hs.story_id
            join users a on a.id = s.author_id
            where h.id in (:highlightIds) and
            """ + VisibilitySql.CAN_SEE_STORY_CONTENT + " group by hs.highlight_id", nativeQuery = true)
    List<StatsRow> findStats(Collection<UUID> highlightIds, UUID viewer);

    interface StatsRow {

        UUID getHighlightId();

        long getTotal();

        UUID getFirstMediaId();

        UUID getCoverStoryMediaId();
    }
}
