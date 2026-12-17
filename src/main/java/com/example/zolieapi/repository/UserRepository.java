package com.example.zolieapi.repository;

import com.example.zolieapi.model.User;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.transaction.annotation.Transactional;

public interface UserRepository extends JpaRepository<User, UUID> {

    String PAGE = " and a.id < :after order by a.id desc limit :limit ";

    Optional<User> findByFirebaseUid(String firebaseUid);

    Optional<User> findByUsername(String username);

    boolean existsByUsername(String username);

    boolean existsByEmailIgnoreCase(String email);

    Optional<User> findFirstByEmailIgnoreCase(String email);

    @Modifying
    @Query("update User u set u.followerCount = u.followerCount + :delta where u.id = :id")
    void addFollowerCount(UUID id, int delta);

    @Modifying
    @Query("update User u set u.followingCount = u.followingCount + :delta where u.id = :id")
    void addFollowingCount(UUID id, int delta);

    @Modifying
    @Query("update User u set u.postCount = u.postCount + :delta where u.id = :id")
    void addPostCount(UUID id, int delta);

    @Transactional
    @Modifying
    @Query("update User u set u.lastActiveAt = current_timestamp where u.id = :id")
    void touchLastActive(UUID id);

    @Query(value = "select exists (select 1 from users a where a.id = :author and " + VisibilitySql.CAN_SEE_AUTHOR + ")",
            nativeQuery = true)
    boolean canSeeContent(UUID viewer, UUID author);

    @Query(value = """
            select a.* from follows f join users a on a.id = f.follower_id
            where f.followed_id = :userId and f.status = 'accepted' and
            """ + VisibilitySql.AUTHOR_ACTIVE + " and " + VisibilitySql.NOT_BLOCKED + PAGE, nativeQuery = true)
    List<User> findFollowers(UUID userId, UUID viewer, UUID after, int limit);

    @Query(value = """
            select a.* from follows f join users a on a.id = f.followed_id
            where f.follower_id = :userId and f.status = 'accepted' and
            """ + VisibilitySql.AUTHOR_ACTIVE + " and " + VisibilitySql.NOT_BLOCKED + PAGE, nativeQuery = true)
    List<User> findFollowing(UUID userId, UUID viewer, UUID after, int limit);

    @Query(value = """
            select a.* from follows f join users a on a.id = f.follower_id
            where f.followed_id = :userId and f.status = 'pending' and
            """ + VisibilitySql.AUTHOR_ACTIVE + PAGE, nativeQuery = true)
    List<User> findFollowRequesters(UUID userId, UUID after, int limit);

    @Query(value = """
            select a.* from post_likes l join users a on a.id = l.user_id
            where l.post_id = :postId and
            """ + VisibilitySql.AUTHOR_ACTIVE + " and " + VisibilitySql.NOT_BLOCKED + PAGE, nativeQuery = true)
    List<User> findPostLikers(UUID postId, UUID viewer, UUID after, int limit);

    @Query(value = """
            select a.* from story_views v join users a on a.id = v.viewer_id
            where v.story_id = :storyId and
            """ + VisibilitySql.AUTHOR_ACTIVE + PAGE, nativeQuery = true)
    List<User> findStoryViewers(UUID storyId, UUID after, int limit);

    @Query(value = """
            select a.* from users a
            where (a.username ilike :pattern escape '\\' or a.display_name ilike :pattern escape '\\'
                   or a.khmer_name ilike :pattern escape '\\') and
            """ + VisibilitySql.AUTHOR_ACTIVE + " and " + VisibilitySql.NOT_BLOCKED
            + " and (a.account_type = 'public' or :viewer <> cast('00000000-0000-0000-0000-000000000000' as uuid)) "
            + PAGE, nativeQuery = true)
    List<User> search(String pattern, UUID viewer, UUID after, int limit);

    @Query(value = """
            select id from users
            where status = 'suspended' and suspended_until is not null and suspended_until <= now()
            order by suspended_until limit :limit for update skip locked
            """, nativeQuery = true)
    List<UUID> findEndedSuspensions(int limit);

    @Modifying
    @Query(value = """
            update users set status = 'active', suspended_until = null
            where id in (:ids) and status = 'suspended' and suspended_until is not null and suspended_until <= now()
            """, nativeQuery = true)
    int liftSuspensions(Collection<UUID> ids);

    @Modifying
    @Query(value = """
            update users set follower_count = follower_count - 1
            where id in (select followed_id from follows where follower_id = :userId and status = 'accepted')
            """, nativeQuery = true)
    void releaseFollowerCounts(UUID userId);

    @Modifying
    @Query(value = """
            update users set following_count = following_count - 1
            where id in (select follower_id from follows where followed_id = :userId and status = 'accepted')
            """, nativeQuery = true)
    void releaseFollowingCounts(UUID userId);

    @Modifying
    @Query(value = """
            update posts set like_count = like_count - 1
            where id in (select post_id from post_likes where user_id = :userId)
            """, nativeQuery = true)
    void releasePostLikeCounts(UUID userId);

    @Modifying
    @Query(value = """
            update reels set like_count = like_count - 1
            where id in (select reel_id from reel_likes where user_id = :userId)
            """, nativeQuery = true)
    void releaseReelLikeCounts(UUID userId);

    @Modifying
    @Query(value = """
            update comments set like_count = like_count - 1
            where id in (select comment_id from comment_likes where user_id = :userId)
            """, nativeQuery = true)
    void releaseCommentLikeCounts(UUID userId);

    @Modifying
    @Query(value = """
            update events set going_count = going_count - 1
            where id in (select event_id from event_rsvps where user_id = :userId and status = 'going')
            """, nativeQuery = true)
    void releaseEventGoingCounts(UUID userId);

    @Modifying
    @Query(value = """
            update events set interested_count = interested_count - 1
            where id in (select event_id from event_rsvps where user_id = :userId and status = 'interested')
            """, nativeQuery = true)
    void releaseEventInterestedCounts(UUID userId);

    @Modifying
    @Query(value = """
            update stories set view_count = view_count - 1
            where id in (select story_id from story_views where viewer_id = :userId)
            """, nativeQuery = true)
    void releaseStoryViewCounts(UUID userId);

    @Modifying
    @Query(value = """
            update story_stickers set response_count = response_count - 1
            where id in (select sticker_id from story_sticker_responses where responder_id = :userId and not remind_me)
            """, nativeQuery = true)
    void releaseStickerResponseCounts(UUID userId);

    @Modifying
    @Query(value = """
            update story_sticker_options o set vote_count = o.vote_count - 1
            from story_sticker_responses r
            where r.responder_id = :userId and r.sticker_id = o.sticker_id and r.option_index = o.position
            """, nativeQuery = true)
    void releaseStickerOptionVotes(UUID userId);

    @Modifying
    @Query(value = """
            update conversation_participants set role = 'owner'
            where (conversation_id, user_id) in (
                select distinct on (p.conversation_id) p.conversation_id, p.user_id
                from conversation_participants p
                where p.user_id <> :userId and p.conversation_id in (
                    select conversation_id from conversation_participants where user_id = :userId and role = 'owner')
                order by p.conversation_id, (p.role = 'admin') desc, p.joined_at)
            """, nativeQuery = true)
    void promoteGroupSuccessors(UUID userId);

    @Modifying
    @Query(value = """
            delete from conversations c
            where c.type = 'group'
              and exists (select 1 from conversation_participants p where p.conversation_id = c.id and p.user_id = :userId)
              and not exists (select 1 from conversation_participants p where p.conversation_id = c.id and p.user_id <> :userId)
            """, nativeQuery = true)
    void deleteGroupsOnlyMemberOf(UUID userId);

    @Modifying
    @Query(value = "update users set delete_after = now() + interval '1 day' where id = :userId", nativeQuery = true)
    void postponeDeletion(UUID userId);

    @Modifying
    @Query(value = """
            update poll_options set vote_count = vote_count - 1
            where id in (select option_id from poll_votes where user_id = :userId)
            """, nativeQuery = true)
    void releasePollVoteCounts(UUID userId);

    @Modifying
    @Query(value = """
            update posts p set comment_count = p.comment_count - gone.total
            from (select c.post_id, count(*) as total from comments c
                  left join comments parent on parent.id = c.parent_id
                  where c.post_id is not null and c.deleted_at is null and c.hidden_reason is null
                    and (c.author_id = :userId or parent.author_id = :userId)
                  group by c.post_id) gone
            where p.id = gone.post_id
            """, nativeQuery = true)
    void releasePostCommentCounts(UUID userId);

    @Modifying
    @Query(value = """
            update reels r set comment_count = r.comment_count - gone.total
            from (select c.reel_id, count(*) as total from comments c
                  left join comments parent on parent.id = c.parent_id
                  where c.reel_id is not null and c.deleted_at is null and c.hidden_reason is null
                    and (c.author_id = :userId or parent.author_id = :userId)
                  group by c.reel_id) gone
            where r.id = gone.reel_id
            """, nativeQuery = true)
    void releaseReelCommentCounts(UUID userId);

    @Query(value = """
            select a.* from follows mine
            join follows theirs on theirs.follower_id = mine.followed_id and theirs.followed_id = :target
                 and theirs.status = 'accepted'
            join users a on a.id = mine.followed_id
            where mine.follower_id = :viewer and mine.status = 'accepted' and a.status = 'active'
            order by a.follower_count desc, a.id limit :limit
            """, nativeQuery = true)
    List<User> findMutualFollowers(UUID viewer, UUID target, int limit);

    @Query(value = """
            select count(*) from follows mine
            join follows theirs on theirs.follower_id = mine.followed_id and theirs.followed_id = :target
                 and theirs.status = 'accepted'
            join users a on a.id = mine.followed_id
            where mine.follower_id = :viewer and mine.status = 'accepted' and a.status = 'active'
            """, nativeQuery = true)
    long countMutualFollowers(UUID viewer, UUID target);

    @Query(value = "select u.* from users u where u.delete_after is not null and u.delete_after <= now() order by u.delete_after limit :limit",
            nativeQuery = true)
    List<User> findDueForDeletion(int limit);

    @Query(value = """
            select a.* from event_rsvps r join users a on a.id = r.user_id
            where r.event_id = :eventId and r.status = :status and
            """ + VisibilitySql.AUTHOR_ACTIVE + " and " + VisibilitySql.NOT_BLOCKED + PAGE, nativeQuery = true)
    List<User> findEventAttendees(UUID eventId, String status, UUID viewer, UUID after, int limit);

    List<User> findByUsernameIn(Collection<String> usernames);

    @Query(value = """
            select a.* from users a
            where a.id in (:ids) and a.id <> :viewer and
            """ + VisibilitySql.AUTHOR_ACTIVE + " and " + VisibilitySql.NOT_BLOCKED, nativeQuery = true)
    List<User> findReachable(UUID viewer, Collection<UUID> ids);

    @Query(value = """
            select a.* from blocks b join users a on a.id = b.blocked_id
            where b.blocker_id = :userId
            """ + PAGE, nativeQuery = true)
    List<User> findBlockedBy(UUID userId, UUID after, int limit);

    @Query(value = """
            select a.* from restrictions r join users a on a.id = r.restricted_id
            where r.restricter_id = :userId and
            """ + VisibilitySql.AUTHOR_ACTIVE + PAGE, nativeQuery = true)
    List<User> findRestrictedBy(UUID userId, UUID after, int limit);

    @Query(value = """
            select a.* from close_friends c join users a on a.id = c.friend_id
            where c.owner_id = :userId and
            """ + VisibilitySql.AUTHOR_ACTIVE + PAGE, nativeQuery = true)
    List<User> findCloseFriendsOf(UUID userId, UUID after, int limit);

    @Query(value = """
            select a.* from users a
            where (:pattern = '%' or a.username ilike :pattern escape '\\' or a.display_name ilike :pattern escape '\\'
                   or a.email ilike :pattern escape '\\')
              and (:status = 'any'
                   or (:status = 'active' and a.status = 'active' and a.delete_after is null)
                   or (:status = 'deleting' and a.delete_after is not null)
                   or (:status in ('suspended', 'deactivated') and a.status = :status))
              and (:verified = 'any' or a.verified = (:verified = 'true'))
              and (a.created_at, a.id) < (:time, :id)
            order by a.created_at desc, a.id desc limit :limit
            """, nativeQuery = true)
    List<User> searchForAdmin(String pattern, String status, String verified, Instant time, UUID id, int limit);
}
