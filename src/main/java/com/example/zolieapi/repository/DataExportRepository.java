package com.example.zolieapi.repository;

import com.example.zolieapi.model.DataExport;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

public interface DataExportRepository extends JpaRepository<DataExport, UUID> {

    Optional<DataExport> findFirstByUserIdOrderByRequestedAtDesc(UUID userId);

    @Query(value = """
            select e.* from data_exports e
            where e.user_id = :userId and e.status in ('queued','running','ready','expired') and e.requested_at > :after
            order by e.requested_at desc limit 1
            """, nativeQuery = true)
    Optional<DataExport> findCountedSince(UUID userId, Instant after);

    @Modifying
    @Query(value = """
            update data_exports set status = 'running', started_at = now(), attempts = attempts + 1
            where id = :id and status = 'queued'
            """, nativeQuery = true)
    int claim(UUID id);

    @Query(value = """
            select e.id from data_exports e
            where e.status = 'queued' order by e.requested_at limit :limit
            """, nativeQuery = true)
    List<UUID> findQueued(int limit);

    @Modifying
    @Query(value = """
            update data_exports set status = case when attempts >= :maxAttempts then 'failed' else 'queued' end,
                   error = case when attempts >= :maxAttempts then 'The export did not finish.' else error end
            where status = 'running' and started_at < :startedBefore
            """, nativeQuery = true)
    int requeueStuck(Instant startedBefore, int maxAttempts);

    @Modifying
    @Query(value = """
            with due as (
                select id, object_key from data_exports
                where status = 'ready' and expires_at <= now()
                order by expires_at limit :limit for update skip locked),
            queued as (
                insert into media_deletion_queue (object_key)
                select object_key from due where object_key is not null)
            update data_exports d set status = 'expired', object_key = null
            from due where d.id = due.id
            """, nativeQuery = true)
    int expireDue(int limit);

    @Modifying
    @Query(value = "delete from data_exports where requested_at < :before and status in ('failed','expired')",
            nativeQuery = true)
    int deleteOlderThan(Instant before);
}
