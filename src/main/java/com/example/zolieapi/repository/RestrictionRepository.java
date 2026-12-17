package com.example.zolieapi.repository;

import com.example.zolieapi.model.Restriction;
import com.example.zolieapi.model.id.RestrictionId;
import java.util.Collection;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

public interface RestrictionRepository extends JpaRepository<Restriction, RestrictionId> {

    @Modifying
    @Query(value = """
            insert into restrictions (restricter_id, restricted_id) values (:restricterId, :restrictedId)
            on conflict do nothing
            """, nativeQuery = true)
    int insertIfAbsent(UUID restricterId, UUID restrictedId);

    @Modifying
    @Query(value = "delete from restrictions where restricter_id = :restricterId and restricted_id = :restrictedId",
            nativeQuery = true)
    int deletePair(UUID restricterId, UUID restrictedId);

    @Query(value = """
            select exists (select 1 from restrictions
                where restricter_id = :restricterId and restricted_id = :restrictedId)
            """, nativeQuery = true)
    boolean isRestricted(UUID restricterId, UUID restrictedId);

    @Query(value = """
            select restricted_id from restrictions
            where restricter_id = :restricterId and restricted_id in (:userIds)
            """, nativeQuery = true)
    List<UUID> findRestrictedAmong(UUID restricterId, Collection<UUID> userIds);

    @Query(value = """
            select restricter_id from restrictions
            where restricted_id = :restrictedId and restricter_id in (:userIds)
            """, nativeQuery = true)
    List<UUID> findRestrictersAmong(UUID restrictedId, Collection<UUID> userIds);

    @Modifying
    @Query(value = """
            update conversation_participants cp set state = :state
            from conversations c
            where c.id = cp.conversation_id and c.type = 'regular' and cp.user_id = :userId
              and ((c.user_a_id = :userId and c.user_b_id = :otherId) or (c.user_a_id = :otherId and c.user_b_id = :userId))
            """, nativeQuery = true)
    void moveDirectChat(UUID userId, UUID otherId, String state);
}
