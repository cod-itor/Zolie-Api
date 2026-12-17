package com.example.zolieapi.repository;

import com.example.zolieapi.model.CloseFriend;
import com.example.zolieapi.model.id.CloseFriendId;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

public interface CloseFriendRepository extends JpaRepository<CloseFriend, CloseFriendId> {

    @Modifying
    @Query(value = "insert into close_friends (owner_id, friend_id) values (:ownerId, :friendId) on conflict do nothing",
            nativeQuery = true)
    void insertIfAbsent(UUID ownerId, UUID friendId);

    @Modifying
    @Query(value = """
            delete from close_friends
            where (owner_id = :first and friend_id = :second) or (owner_id = :second and friend_id = :first)
            """, nativeQuery = true)
    void deleteBetween(UUID first, UUID second);

    @Query(value = """
            select cf.friend_id from close_friends cf
            join users u on u.id = cf.friend_id join users a on a.id = cf.owner_id
            where cf.owner_id = :authorId and u.status = 'active' and u.deleted_at is null
              and (a.account_type = 'public' or exists (select 1 from follows f
                  where f.follower_id = cf.friend_id and f.followed_id = cf.owner_id and f.status = 'accepted'))
              and not exists (select 1 from blocks b
                  where (b.blocker_id = cf.owner_id and b.blocked_id = cf.friend_id)
                     or (b.blocker_id = cf.friend_id and b.blocked_id = cf.owner_id))
            """, nativeQuery = true)
    List<UUID> findLiveAudience(UUID authorId);
}
