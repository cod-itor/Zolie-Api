package com.example.zolieapi.repository;

import com.example.zolieapi.model.IdempotencyKey;
import com.example.zolieapi.model.id.IdempotencyKeyId;
import java.time.Instant;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

public interface IdempotencyKeyRepository extends JpaRepository<IdempotencyKey, IdempotencyKeyId> {

    @Query(value = "select 1 from (select pg_advisory_xact_lock(hashtextextended(:key, 0))) locked", nativeQuery = true)
    Integer lock(String key);

    @Modifying
    @Query("delete from IdempotencyKey k where k.createdAt < :before")
    int deleteOlderThan(Instant before);
}
