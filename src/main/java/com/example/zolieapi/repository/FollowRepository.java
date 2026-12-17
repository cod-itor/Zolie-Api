package com.example.zolieapi.repository;

import com.example.zolieapi.model.Follow;
import com.example.zolieapi.model.id.FollowId;
import java.util.Collection;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

public interface FollowRepository extends JpaRepository<Follow, FollowId> {

    @Modifying
    @Query(value = """
            insert into follows (follower_id, followed_id, status, accepted_at)
            values (:followerId, :followedId, :status, case when :status = 'accepted' then now() end)
            on conflict do nothing
            """, nativeQuery = true)
    int insert(UUID followerId, UUID followedId, String status);

    @Modifying
    @Query(value = """
            update follows set status = 'accepted', accepted_at = now()
            where follower_id = :followerId and followed_id = :followedId and status = 'pending'
            """, nativeQuery = true)
    int acceptPending(UUID followerId, UUID followedId);

    @Modifying
    @Query(value = """
            delete from follows
            where follower_id = :followerId and followed_id = :followedId and status = :status
            """, nativeQuery = true)
    int deleteWithStatus(UUID followerId, UUID followedId, String status);

    @Modifying
    @Query(value = """
            update users set following_count = following_count + 1
            where id in (select follower_id from follows where followed_id = :userId and status = 'pending')
            """, nativeQuery = true)
    void countPendingAsFollowing(UUID userId);

    @Modifying
    @Query(value = """
            update follows set status = 'accepted', accepted_at = now()
            where followed_id = :userId and status = 'pending'
            """, nativeQuery = true)
    int acceptAllPending(UUID userId);

    @Query(value = """
            select f.follower_id from follows f join users u on u.id = f.follower_id
            where f.followed_id = :authorId and f.status = 'accepted'
              and u.status = 'active' and u.deleted_at is null
              and not exists (select 1 from blocks b
                  where (b.blocker_id = :authorId and b.blocked_id = f.follower_id)
                     or (b.blocker_id = f.follower_id and b.blocked_id = :authorId))
            """, nativeQuery = true)
    List<UUID> findLiveAudience(UUID authorId);

    @Query(value = """
            select followed_id as userId, status as status from follows
            where follower_id = :followerId and followed_id in (:userIds)
            """, nativeQuery = true)
    List<StatusRow> findStatuses(UUID followerId, Collection<UUID> userIds);

    interface StatusRow {

        UUID getUserId();

        String getStatus();
    }
}
