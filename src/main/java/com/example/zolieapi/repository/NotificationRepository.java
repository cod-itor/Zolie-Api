package com.example.zolieapi.repository;

import com.example.zolieapi.model.Notification;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

public interface NotificationRepository extends JpaRepository<Notification, UUID> {

    @Query(value = """
            select n.* from notifications n
            where n.recipient_id = :userId and (n.created_at, n.id) < (:time, :id)
              and not exists (select 1 from blocks b
                  where (b.blocker_id = :userId and b.blocked_id = n.actor_id)
                     or (b.blocker_id = n.actor_id and b.blocked_id = :userId))
            order by n.created_at desc, n.id desc limit :limit
            """, nativeQuery = true)
    List<Notification> findPage(UUID userId, Instant time, UUID id, int limit);

    @Query(value = """
            with scoped as (
                select n.id, n.actor_id, n.created_at, n.read_at,
                       case when n.type in ('post_like', 'reel_like', 'comment_like', 'comment') and n.target_id is not null
                            then n.type || ':' || n.target_id || ':' || floor(extract(epoch from
                                 (max(n.created_at) over (partition by n.type, n.target_id) - n.created_at)) / 86400)
                            else n.id::text end as group_key
                from notifications n
                where n.recipient_id = :userId
                  and not exists (select 1 from blocks b
                      where (b.blocker_id = :userId and b.blocked_id = n.actor_id)
                         or (b.blocker_id = n.actor_id and b.blocked_id = :userId))
            ), grouped as (
                select (array_agg(id order by created_at desc, id desc))[1] as latest_id,
                       max(created_at) as latest_at,
                       count(distinct actor_id) as actor_count,
                       array_to_string((array_agg(actor_id::text order by created_at desc, id desc))[1:20], ',') as actor_ids,
                       bool_or(read_at is null) as unread
                from scoped group by group_key
            )
            select latest_id as latestId, actor_count as actorCount, actor_ids as actorIds, unread as unread
            from grouped
            where (latest_at, latest_id) < (:time, :id)
            order by latest_at desc, latest_id desc
            limit :limit
            """, nativeQuery = true)
    List<GroupRow> findGroupedPage(UUID userId, Instant time, UUID id, int limit);

    @Query(value = """
            select count(*) from notifications n
            where n.recipient_id = :recipientId and n.read_at is null
              and not exists (select 1 from blocks b
                  where (b.blocker_id = :recipientId and b.blocked_id = n.actor_id)
                     or (b.blocker_id = n.actor_id and b.blocked_id = :recipientId))
            """, nativeQuery = true)
    long countUnread(UUID recipientId);

    @Query(value = """
            select exists (select 1 from notifications n
                where n.recipient_id = :recipientId and n.actor_id = :actorId and n.type = :type
                  and n.target_id is not distinct from :targetId and n.created_at > now() - interval '1 day')
            """, nativeQuery = true)
    boolean existsRecent(UUID recipientId, UUID actorId, String type, UUID targetId);

    @Modifying
    @Query("update Notification n set n.readAt = current_timestamp "
            + "where n.recipientId = :userId and n.readAt is null and n.createdAt <= :upTo")
    void markReadUpTo(UUID userId, Instant upTo);

    interface GroupRow {

        UUID getLatestId();

        long getActorCount();

        String getActorIds();

        Boolean getUnread();
    }
}
