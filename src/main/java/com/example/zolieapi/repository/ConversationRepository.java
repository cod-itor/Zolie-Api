package com.example.zolieapi.repository;

import com.example.zolieapi.model.Conversation;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

public interface ConversationRepository extends JpaRepository<Conversation, UUID> {

    @Query(value = """
            select c.* from conversations c
            where c.type = 'regular' and c.user_a_id = :userA and c.user_b_id = :userB
            """, nativeQuery = true)
    Optional<Conversation> findRegular(UUID userA, UUID userB);

    Optional<Conversation> findByMatchId(UUID matchId);

    @Query(value = "select 1 from (select pg_advisory_xact_lock(hashtextextended(:pairKey, 0))) locked",
            nativeQuery = true)
    Integer lockPair(String pairKey);

    List<Conversation> findByMatchIdIn(Collection<UUID> matchIds);

    @Query(value = """
            select c.* from conversations c
            join conversation_participants cp on cp.conversation_id = c.id and cp.user_id = :userId
            left join matches m on m.id = c.match_id
            where (c.match_id is null or m.status = 'active')
              and (c.type = 'dating' or c.last_message_at is not null)
              and (cp.cleared_at is null or c.last_message_at > cp.cleared_at)
              and not exists (select 1 from blocks b
                  where (b.blocker_id = c.user_a_id and b.blocked_id = c.user_b_id)
                     or (b.blocker_id = c.user_b_id and b.blocked_id = c.user_a_id))
              and ((:folder = 'inbox' and c.type in ('regular', 'group') and cp.state = 'inbox')
                or (:folder = 'requests' and cp.state = 'request' and not cp.hidden_request)
                or (:folder = 'hidden_requests' and cp.state = 'request' and cp.hidden_request)
                or (:folder = 'dating' and c.type = 'dating')
                or (:folder = 'unread' and cp.state = 'inbox' and exists (select 1 from messages um
                    where um.conversation_id = c.id and um.deleted_at is null and um.sender_id <> :userId
                      and um.created_at > coalesce(cp.last_read_at, 'epoch'::timestamptz)
                      and um.created_at > coalesce(cp.cleared_at, 'epoch'::timestamptz))))
              and (cast(:pattern as text) is null or c.title ilike :pattern escape '\\' or exists (select 1 from users ou
                  where ou.id = case when c.user_a_id = :userId then c.user_b_id else c.user_a_id end
                    and (ou.username ilike :pattern escape '\\' or ou.display_name ilike :pattern escape '\\')))
              and (not :excludePinned or cp.pinned_at is null)
              and (coalesce(c.last_message_at, c.created_at), c.id) < (:time, :id)
            order by coalesce(c.last_message_at, c.created_at) desc, c.id desc
            limit :limit
            """, nativeQuery = true)
    List<Conversation> findForUser(UUID userId, String folder, String pattern, boolean excludePinned, Instant time,
                                   UUID id, int limit);

    @Query(value = """
            select c.* from conversations c
            join conversation_participants cp on cp.conversation_id = c.id and cp.user_id = :userId
            where cp.pinned_at is not null and cp.state = 'inbox' and c.type in ('regular', 'group')
              and c.last_message_at is not null
              and (cp.cleared_at is null or c.last_message_at > cp.cleared_at)
              and not exists (select 1 from blocks b
                  where (b.blocker_id = c.user_a_id and b.blocked_id = c.user_b_id)
                     or (b.blocker_id = c.user_b_id and b.blocked_id = c.user_a_id))
            order by cp.pinned_at desc
            """, nativeQuery = true)
    List<Conversation> findPinned(UUID userId);

    @Modifying
    @Query(value = """
            delete from conversations c where c.type = 'group' and c.created_at < now() - interval '1 hour'
              and not exists (select 1 from conversation_participants p where p.conversation_id = c.id)
            """, nativeQuery = true)
    int deleteEmptyGroups();

    @Modifying(flushAutomatically = true)
    @Query("update Conversation c set c.lastMessageAt = :time where c.id = :id "
            + "and (c.lastMessageAt is null or c.lastMessageAt < :time)")
    void touch(UUID id, Instant time);
}
