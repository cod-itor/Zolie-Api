package com.example.zolieapi.repository;

import com.example.zolieapi.model.ModerationAction;
import com.example.zolieapi.model.enums.ReportTarget;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface ModerationActionRepository extends JpaRepository<ModerationAction, UUID> {

    List<ModerationAction> findTop50ByTargetTypeAndTargetIdOrderByCreatedAtDesc(ReportTarget targetType, UUID targetId);

    @Query(value = """
            select m.* from moderation_actions m
            where (m.created_at, m.id) < (:time, :id)
            order by m.created_at desc, m.id desc limit :limit
            """, nativeQuery = true)
    List<ModerationAction> findPage(Instant time, UUID id, int limit);
}
