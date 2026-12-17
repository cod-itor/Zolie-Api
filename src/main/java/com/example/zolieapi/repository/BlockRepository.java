package com.example.zolieapi.repository;

import com.example.zolieapi.model.Block;
import com.example.zolieapi.model.id.BlockId;
import java.util.Collection;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

public interface BlockRepository extends JpaRepository<Block, BlockId> {

    @Modifying
    @Query(value = "insert into blocks (blocker_id, blocked_id) values (:blockerId, :blockedId) on conflict do nothing",
            nativeQuery = true)
    void insertIfAbsent(UUID blockerId, UUID blockedId);

    @Query(value = """
            select exists (select 1 from blocks
                where (blocker_id = :first and blocked_id = :second)
                   or (blocker_id = :second and blocked_id = :first))
            """, nativeQuery = true)
    boolean existsBetween(UUID first, UUID second);

    @Query(value = """
            select case when b.blocker_id = :userId then b.blocked_id else b.blocker_id end from blocks b
            where (b.blocker_id = :userId and b.blocked_id in (:otherIds))
               or (b.blocked_id = :userId and b.blocker_id in (:otherIds))
            """, nativeQuery = true)
    List<UUID> findBlockedAmong(UUID userId, Collection<UUID> otherIds);
}
