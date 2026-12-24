package com.example.zolieapi.repository;

import com.example.zolieapi.model.MediaAsset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

public interface MediaAssetRepository extends JpaRepository<MediaAsset, UUID> {

    @Query(value = """
            select exists (select 1 from post_media where media_id = :mediaId)
                or exists (select 1 from reels where video_id = :mediaId)
                or exists (select 1 from stories where media_id = :mediaId)
                or exists (select 1 from events where cover_media_id = :mediaId)
                or exists (select 1 from sounds where audio_media_id = :mediaId)
                or exists (select 1 from highlights where cover_media_id = :mediaId)
            """, nativeQuery = true)
    boolean isAttached(UUID mediaId);

    @Query(value = """
            select m.* from media_assets m
            where m.kind = 'video' and m.purpose in ('post', 'story', 'chat') and m.status = 'ready'
              and m.poster_key is null and m.poster_attempts < 3
              and (m.optimized_at is not null or m.optimize_attempts >= 3)
            order by m.created_at desc limit 1 for update skip locked
            """, nativeQuery = true)
    Optional<MediaAsset> findNextWithoutPoster();

    @Query(value = """
            select m.* from media_assets m
            where m.kind = 'video' and m.purpose in ('post', 'story', 'chat') and m.status = 'ready'
              and m.optimized_at is null and m.optimize_attempts < 3
            order by m.created_at desc limit 1 for update skip locked
            """, nativeQuery = true)
    Optional<MediaAsset> findNextToOptimize();

    @Modifying
    @Query(value = "delete from media_assets where status = 'uploading' and created_at < now() - interval '24 hours'",
            nativeQuery = true)
    int deleteAbandonedUploads();

    @Modifying
    @Query(value = """
            delete from media_assets m
            where m.created_at < now() - interval '24 hours'
              and m.purpose in ('post', 'story', 'reel', 'chat', 'event', 'sound')
              and not exists (select 1 from post_media x where x.media_id = m.id)
              and not exists (select 1 from stories x where x.media_id = m.id)
              and not exists (select 1 from reels x where x.video_id = m.id or x.thumbnail_id = m.id)
              and not exists (select 1 from messages x where x.media_id = m.id)
              and not exists (select 1 from events x where x.cover_media_id = m.id)
              and not exists (select 1 from sounds x where x.audio_media_id = m.id)
              and not exists (select 1 from highlights x where x.cover_media_id = m.id)
            """, nativeQuery = true)
    int deleteUnusedUploads();

    @Modifying
    @Query(value = "delete from notifications where created_at < now() - interval '90 days'", nativeQuery = true)
    int deleteOldNotifications();

    @Query(value = "select id, object_key as objectKey from media_deletion_queue where attempts < 20 order by queued_at limit :limit",
            nativeQuery = true)
    List<DeletionRow> findQueuedDeletions(int limit);

    @Modifying
    @Query(value = "delete from media_deletion_queue where id = :id", nativeQuery = true)
    void removeQueuedDeletion(long id);

    @Modifying
    @Query(value = """
            update media_deletion_queue set attempts = attempts + 1, last_error = :error, queued_at = now()
            where id = :id
            """, nativeQuery = true)
    void markDeletionFailed(long id, String error);

    @Query(value = "select pg_try_advisory_xact_lock(hashtextextended(:name, 0))", nativeQuery = true)
    boolean tryLockJob(String name);

    interface DeletionRow {

        Long getId();

        String getObjectKey();
    }
}
