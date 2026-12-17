package com.example.zolieapi.repository;

import com.example.zolieapi.model.User;
import java.util.Collection;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;

public interface SuggestionRepository extends Repository<User, UUID> {

    String NOT_FOLLOWED_BY_ME = " not exists (select 1 from follows mf where mf.follower_id = :viewer and mf.followed_id = ";

    String INTEREST_MATCHES = """
             cross join lateral (
                select x.id, cu.follower_count, cu.last_active_at from (
                    (select ui.user_id as id from user_interests ui join users iu on iu.id = ui.user_id
                     where ui.interest_id = m.interest_id and iu.id <> :viewer and iu.status = 'active'
                       and iu.deleted_at is null and iu.account_type = 'public'
                     order by iu.follower_count desc, iu.last_active_at desc nulls last, iu.id limit 40)
                    union
                    (select p.author_id from interest_hashtags ih join hashtags h on h.tag = ih.tag
                     cross join lateral (select ph.post_id from post_hashtags ph where ph.hashtag_id = h.id
                                         order by ph.created_at desc limit 40) tagged
                     join posts p on p.id = tagged.post_id
                     where ih.interest_id = m.interest_id and p.deleted_at is null and p.visibility = 'public')
                    union
                    (select r.author_id from interest_hashtags ih join hashtags h on h.tag = ih.tag
                     cross join lateral (select rh.reel_id from reel_hashtags rh where rh.hashtag_id = h.id
                                         order by rh.created_at desc limit 40) tagged
                     join reels r on r.id = tagged.reel_id
                     where ih.interest_id = m.interest_id and r.deleted_at is null and r.status = 'ready'
                       and r.visibility = 'public')
                ) x join users cu on cu.id = x.id
                where cu.id <> :viewer and cu.status = 'active' and cu.deleted_at is null and cu.account_type = 'public'
                order by cu.follower_count desc, cu.last_active_at desc nulls last, cu.id limit 40) c \
            """;

    @Query(value = """
            select f.follower_id as userId, 1 as total, null as label from follows f
            where f.followed_id = :viewer and f.status = 'accepted' and
            """ + NOT_FOLLOWED_BY_ME + "f.follower_id) " + """
            order by f.created_at desc limit :limit
            """, nativeQuery = true)
    List<SourceRow> findFollowingMe(UUID viewer, int limit);

    @Query(value = """
            select f2.followed_id as userId, count(*) as total,
                   (array_agg(mid.display_name order by mid.follower_count desc, mid.id))[1] as label
            from (select followed_id from follows where follower_id = :viewer and status = 'accepted'
                  order by created_at desc limit 200) f1
            join follows f2 on f2.follower_id = f1.followed_id and f2.status = 'accepted'
            join users mid on mid.id = f1.followed_id and mid.status = 'active' and mid.deleted_at is null
            where f2.followed_id <> :viewer and
            """ + NOT_FOLLOWED_BY_ME + "f2.followed_id) " + """
            group by f2.followed_id order by count(*) desc, f2.followed_id limit :limit
            """, nativeQuery = true)
    List<SourceRow> findFriendsOfFriends(UUID viewer, int limit);

    @Query(value = """
            select c.id as userId, count(*) as total, (array_agg(m.name_en order by m.interest_id))[1] as label
            from (select ui.interest_id, i.name_en from user_interests ui join interests i on i.id = ui.interest_id
                  where ui.user_id = :viewer) m
            """ + INTEREST_MATCHES + """
            group by c.id
            order by count(*) desc, max(c.follower_count) desc, max(c.last_active_at) desc nulls last, c.id
            limit :limit
            """, nativeQuery = true)
    List<SourceRow> findSharedInterests(UUID viewer, int limit);

    @Query(value = """
            select u.id as userId, u.follower_count as total, u.city as label
            from users u join users me on me.id = :viewer
            where me.city is not null and lower(u.city) = lower(me.city) and u.id <> :viewer
              and u.status = 'active' and u.deleted_at is null and u.account_type = 'public'
            order by u.follower_count desc, u.id limit :limit
            """, nativeQuery = true)
    List<SourceRow> findPopularInMyCity(UUID viewer, int limit);

    @Query(value = """
            select u.id as userId, u.follower_count as total, null as label from users u
            where u.status = 'active' and u.deleted_at is null and u.account_type = 'public' and u.post_count > 0
              and u.last_active_at > now() - interval '7 days' and u.id <> :viewer
            order by u.follower_count desc, u.id limit :limit
            """, nativeQuery = true)
    List<SourceRow> findActiveCreators(UUID viewer, int limit);

    @Query(value = """
            select m.interest_id as interestId, c.id as userId
            from (select i.id as interest_id from interests i where i.id in (:interestIds)) m
            """ + INTEREST_MATCHES + """
            order by m.interest_id, c.follower_count desc, c.last_active_at desc nulls last, c.id
            """, nativeQuery = true)
    List<CreatorRow> findCreatorsByInterest(UUID viewer, Collection<Integer> interestIds);

    @Query(value = """
            select a.* from users a join users me on me.id = :viewer
            where a.id in (:ids) and a.id <> :viewer and
            """ + VisibilitySql.AUTHOR_ACTIVE + " and " + VisibilitySql.NOT_BLOCKED + " and "
            + NOT_FOLLOWED_BY_ME + "a.id) " + """
              and not exists (select 1 from mutes mu where mu.muter_id = :viewer and mu.muted_id = a.id)
              and ((age_years(a.date_of_birth) >= 18) = (age_years(me.date_of_birth) >= 18)
                   or exists (select 1 from follows fm where fm.follower_id = a.id and fm.followed_id = :viewer
                              and fm.status = 'accepted'))
            """, nativeQuery = true)
    List<User> findSuggestable(UUID viewer, Collection<UUID> ids);

    interface SourceRow {

        UUID getUserId();

        long getTotal();

        String getLabel();
    }

    interface CreatorRow {

        Integer getInterestId();

        UUID getUserId();
    }
}
