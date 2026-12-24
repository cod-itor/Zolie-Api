package com.example.zolieapi.repository;

import com.example.zolieapi.model.ConversationParticipant;
import com.example.zolieapi.model.id.ParticipantId;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

public interface ConversationParticipantRepository extends JpaRepository<ConversationParticipant, ParticipantId> {

    interface PeerRow {

        UUID getConversationId();

        UUID getUserId();

        boolean getIsGroup();
    }

    @Query(value = """
            select p.conversation_id as "conversationId", o.user_id as "userId", (c.type = 'group') as "isGroup"
            from conversation_participants p
            join conversations c on c.id = p.conversation_id
            join conversation_participants o on o.conversation_id = p.conversation_id and o.user_id <> p.user_id
            where p.user_id = :userId
            """, nativeQuery = true)
    List<PeerRow> findPeersOf(UUID userId);

    @Query("select p from ConversationParticipant p where p.id.userId = :userId and p.id.conversationId in :conversationIds")
    List<ConversationParticipant> findForUser(UUID userId, Collection<UUID> conversationIds);

    @Query("select p from ConversationParticipant p where p.id.conversationId = :conversationId "
            + "order by p.joinedAt, p.id.userId")
    List<ConversationParticipant> findMembers(UUID conversationId);

    @Query("select count(p) from ConversationParticipant p where p.id.conversationId = :conversationId")
    long countMembers(UUID conversationId);

    @Query(value = """
            select conversation_id as conversationId, count(*) as total from conversation_participants
            where conversation_id in (:conversationIds) group by conversation_id
            """, nativeQuery = true)
    List<MemberCountRow> countMembers(Collection<UUID> conversationIds);

    @Query(value = """
            select cp.user_id as userId, cp.muted as muted, (cp.state = 'request') as pending
            from conversation_participants cp
            where cp.conversation_id = :conversationId and cp.user_id <> :senderId
              and (:includePending or cp.state = 'inbox')
              and coalesce(cp.cleared_at, 'epoch'::timestamptz) < :visibleFrom
              and not exists (select 1 from blocks b
                  where (b.blocker_id = cp.user_id and b.blocked_id = :senderId)
                     or (b.blocker_id = :senderId and b.blocked_id = cp.user_id))
            """, nativeQuery = true)
    List<RecipientRow> findRecipients(UUID conversationId, UUID senderId, boolean includePending, Instant visibleFrom);

    @Query(value = """
            select distinct other.user_id from conversation_participants me
            join conversations c on c.id = me.conversation_id and c.type <> 'group'
            left join matches m on m.id = c.match_id
            join conversation_participants other on other.conversation_id = c.id and other.user_id <> me.user_id
            join users u on u.id = other.user_id
            where me.user_id = :userId and me.state = 'inbox' and other.state = 'inbox'
              and (c.match_id is null or m.status = 'active')
              and (c.type = 'dating' or c.last_message_at is not null)
              and u.status = 'active' and u.deleted_at is null and u.show_online_status
              and not exists (select 1 from restrictions r
                  where r.restricter_id = me.user_id and r.restricted_id = other.user_id)
              and not exists (select 1 from blocks b
                  where (b.blocker_id = me.user_id and b.blocked_id = other.user_id)
                     or (b.blocker_id = other.user_id and b.blocked_id = me.user_id))
            """, nativeQuery = true)
    List<UUID> findPresencePartners(UUID userId);

    @Query("select p from ConversationParticipant p where p.id.conversationId in :conversationIds")
    List<ConversationParticipant> findAllInConversations(Collection<UUID> conversationIds);

    @Query(value = "select count(*) from conversation_participants where user_id = :userId and pinned_at is not null",
            nativeQuery = true)
    long countPinned(UUID userId);

    @Modifying
    @Query(value = """
            update conversation_participants set hidden_request = true
            where conversation_id = :conversationId and user_id = :userId and state = 'request'
            """, nativeQuery = true)
    void markHiddenRequest(UUID conversationId, UUID userId);

    @Modifying
    @Query(value = """
            update conversation_participants set hidden_request = false
            where conversation_id = :conversationId and user_id = :userId
            """, nativeQuery = true)
    void clearHiddenRequest(UUID conversationId, UUID userId);

    interface MemberCountRow {

        UUID getConversationId();

        long getTotal();
    }

    interface RecipientRow {

        UUID getUserId();

        Boolean getMuted();

        Boolean getPending();
    }
}
