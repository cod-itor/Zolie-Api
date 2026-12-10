package com.example.zolieapi.repository;

import com.example.zolieapi.model.ConversationParticipant;
import com.example.zolieapi.model.id.ParticipantId;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface ConversationParticipantRepository extends JpaRepository<ConversationParticipant, ParticipantId> {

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
