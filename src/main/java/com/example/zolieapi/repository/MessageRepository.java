package com.example.zolieapi.repository;

import com.example.zolieapi.model.Message;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

public interface MessageRepository extends JpaRepository<Message, UUID> {

    long countByConversationIdAndSenderId(UUID conversationId, UUID senderId);

    Optional<Message> findBySenderIdAndClientMessageId(UUID senderId, UUID clientMessageId);

    @Query(value = """
            select m.* from messages m
            where m.conversation_id = :conversationId and m.deleted_at is null and m.created_at > :visibleAfter
              and (m.created_at, m.id) < (:time, :id)
              and not exists (select 1 from blocks b
                  where (b.blocker_id = :viewer and b.blocked_id = m.sender_id)
                     or (b.blocker_id = m.sender_id and b.blocked_id = :viewer))
              and not exists (select 1 from message_hides h where h.user_id = :viewer and h.message_id = m.id)
            order by m.created_at desc, m.id desc limit :limit
            """, nativeQuery = true)
    List<Message> findPage(UUID conversationId, UUID viewer, Instant visibleAfter, Instant time, UUID id, int limit);

    @Query(value = """
            select m.* from messages m
            where m.conversation_id = :conversationId and m.deleted_at is null and m.created_at > :visibleAfter
              and m.media_id is not null and (m.created_at, m.id) < (:time, :id)
              and not exists (select 1 from blocks b
                  where (b.blocker_id = :viewer and b.blocked_id = m.sender_id)
                     or (b.blocker_id = m.sender_id and b.blocked_id = :viewer))
              and not exists (select 1 from message_hides h where h.user_id = :viewer and h.message_id = m.id)
            order by m.created_at desc, m.id desc limit :limit
            """, nativeQuery = true)
    List<Message> findMediaPage(UUID conversationId, UUID viewer, Instant visibleAfter, Instant time, UUID id,
                                int limit);

    @Query(value = """
            select distinct on (m.conversation_id) m.* from messages m
            join conversation_participants cp on cp.conversation_id = m.conversation_id and cp.user_id = :userId
            where m.conversation_id in (:conversationIds) and m.deleted_at is null
              and m.created_at > coalesce(cp.cleared_at, 'epoch'::timestamptz)
              and not exists (select 1 from blocks b
                  where (b.blocker_id = :userId and b.blocked_id = m.sender_id)
                     or (b.blocker_id = m.sender_id and b.blocked_id = :userId))
              and not exists (select 1 from message_hides h where h.user_id = :userId and h.message_id = m.id)
            order by m.conversation_id, m.created_at desc, m.id desc
            """, nativeQuery = true)
    List<Message> findLatest(UUID userId, Collection<UUID> conversationIds);

    @Query(value = """
            select m.conversation_id as conversationId, count(*) as total
            from messages m
            join conversation_participants cp on cp.conversation_id = m.conversation_id and cp.user_id = :userId
            where m.conversation_id in (:conversationIds) and m.deleted_at is null and m.sender_id <> :userId
              and m.created_at > coalesce(cp.last_read_at, 'epoch'::timestamptz)
              and m.created_at > coalesce(cp.cleared_at, 'epoch'::timestamptz)
              and not exists (select 1 from blocks b
                  where (b.blocker_id = :userId and b.blocked_id = m.sender_id)
                     or (b.blocker_id = m.sender_id and b.blocked_id = :userId))
              and m.unsent_at is null
              and not exists (select 1 from message_hides h where h.user_id = :userId and h.message_id = m.id)
            group by m.conversation_id
            """, nativeQuery = true)
    List<UnreadRow> countUnread(UUID userId, Collection<UUID> conversationIds);

    @Query(value = """
            select m.* from messages m
            where m.conversation_id = :conversationId and m.deleted_at is null and m.unsent_at is null
              and m.created_at > :visibleAfter and m.text ilike :pattern escape '\\'
              and (m.created_at, m.id) < (:time, :id)
              and not exists (select 1 from blocks b
                  where (b.blocker_id = :viewer and b.blocked_id = m.sender_id)
                     or (b.blocker_id = m.sender_id and b.blocked_id = :viewer))
              and not exists (select 1 from message_hides h where h.user_id = :viewer and h.message_id = m.id)
            order by m.created_at desc, m.id desc limit :limit
            """, nativeQuery = true)
    List<Message> searchInConversation(UUID conversationId, UUID viewer, Instant visibleAfter, String pattern,
                                       Instant time, UUID id, int limit);

    @Query(value = """
            select m.* from messages m
            join conversation_participants cp on cp.conversation_id = m.conversation_id and cp.user_id = :viewer
            join conversations c on c.id = m.conversation_id
            left join matches mt on mt.id = c.match_id
            where m.deleted_at is null and m.unsent_at is null and m.text ilike :pattern escape '\\'
              and m.created_at > coalesce(cp.cleared_at, 'epoch'::timestamptz)
              and (c.match_id is null or mt.status = 'active')
              and (m.created_at, m.id) < (:time, :id)
              and not exists (select 1 from blocks b
                  where (b.blocker_id = :viewer and b.blocked_id = m.sender_id)
                     or (b.blocker_id = m.sender_id and b.blocked_id = :viewer))
              and not exists (select 1 from blocks b
                  where (b.blocker_id = c.user_a_id and b.blocked_id = c.user_b_id)
                     or (b.blocker_id = c.user_b_id and b.blocked_id = c.user_a_id))
              and not exists (select 1 from message_hides h where h.user_id = :viewer and h.message_id = m.id)
            order by m.created_at desc, m.id desc limit :limit
            """, nativeQuery = true)
    List<Message> searchMine(UUID viewer, String pattern, Instant time, UUID id, int limit);

    @Query(value = """
            select count(*) from conversations c
            join conversation_participants cp on cp.conversation_id = c.id and cp.user_id = :userId
            left join matches mt on mt.id = c.match_id
            where cp.state = 'inbox' and (c.match_id is null or mt.status = 'active')
              and not exists (select 1 from blocks b
                  where (b.blocker_id = c.user_a_id and b.blocked_id = c.user_b_id)
                     or (b.blocker_id = c.user_b_id and b.blocked_id = c.user_a_id))
              and exists (select 1 from messages m
                  where m.conversation_id = c.id and m.deleted_at is null and m.unsent_at is null
                    and m.sender_id <> :userId
                    and m.created_at > coalesce(cp.last_read_at, 'epoch'::timestamptz)
                    and m.created_at > coalesce(cp.cleared_at, 'epoch'::timestamptz)
                    and not exists (select 1 from blocks b
                        where (b.blocker_id = :userId and b.blocked_id = m.sender_id)
                           or (b.blocker_id = m.sender_id and b.blocked_id = :userId))
                    and not exists (select 1 from message_hides h where h.user_id = :userId and h.message_id = m.id))
            """, nativeQuery = true)
    long countUnreadConversations(UUID userId);

    Optional<Message> findFirstByConversationIdAndDeletedAtIsNullOrderByCreatedAtDescIdDesc(UUID conversationId);

    @Modifying
    @Query(value = "insert into message_hides (message_id, user_id) values (:messageId, :userId) on conflict do nothing",
            nativeQuery = true)
    void hide(UUID messageId, UUID userId);

    @Query(value = "select exists (select 1 from message_hides where message_id = :messageId and user_id = :userId)",
            nativeQuery = true)
    boolean isHidden(UUID messageId, UUID userId);

    interface UnreadRow {

        UUID getConversationId();

        long getTotal();
    }

}
