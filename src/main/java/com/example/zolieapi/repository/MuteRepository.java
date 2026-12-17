package com.example.zolieapi.repository;

import com.example.zolieapi.model.Mute;
import com.example.zolieapi.model.id.MuteId;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface MuteRepository extends JpaRepository<Mute, MuteId> {

    @Query(value = """
            select m.* from mutes m join users a on a.id = m.muted_id
            where m.muter_id = :viewer and
            """ + VisibilitySql.AUTHOR_ACTIVE + """
              and (m.created_at, m.muted_id) < (:time, :id)
            order by m.created_at desc, m.muted_id desc limit :limit
            """, nativeQuery = true)
    List<Mute> findPage(UUID viewer, Instant time, UUID id, int limit);

    @Query(value = "select muter_id from mutes where muted_id = :authorId and mute_posts", nativeQuery = true)
    List<UUID> findPostMuters(UUID authorId);

    @Query(value = "select muter_id from mutes where muted_id = :authorId and mute_stories", nativeQuery = true)
    List<UUID> findStoryMuters(UUID authorId);
}
