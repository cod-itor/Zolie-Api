package com.example.zolieapi.repository;

import com.example.zolieapi.model.User;
import java.util.Collection;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;

public interface SuggestionRepository extends Repository<User, UUID> {

    String NOT_FOLLOWED_BY_ME = " not exists (select 1 from follows mf where mf.follower_id = :viewer and mf.followed_id = ";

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
            select c.id as userId, count(*) as total, (array_agg(i.name_en order by i.id))[1] as label
            from user_interests mine
            join interests i on i.id = mine.interest_id
            cross join lateral (
                select u.id from user_interests ui join users u on u.id = ui.user_id
                where ui.interest_id = mine.interest_id and u.id <> :viewer and u.status = 'active'
                  and u.deleted_at is null and u.last_active_at > now() - interval '30 days'
                order by u.follower_count desc, u.id limit 40) c
            where mine.user_id = :viewer
            group by c.id order by count(*) desc, c.id limit :limit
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
            select x.interestId as interestId, x.userId as userId from (
                select i.id as interestId, c.id as userId, c.weight as weight,
                       row_number() over (partition by i.id order by c.weight desc, c.id) as position
                from interests i
                cross join lateral (
                    select pick.id, max(pick.weight) as weight from (
                        (select u.id, u.follower_count::float8 as weight
                         from user_interests ui join users u on u.id = ui.user_id
                         where ui.interest_id = i.id and u.post_count > 0
                           and u.last_active_at > now() - interval '30 days'
                         order by u.follower_count desc, u.id limit 20)
                        union all
                        (select s.author_id, sum(s.score) * 10 from post_scores s
                         where s.is_public and s.interest_ids @> array[i.id]
                         group by s.author_id order by sum(s.score) desc limit 20)
                    ) pick group by pick.id) c
                where i.id in (:interestIds) and c.id <> :viewer
            ) x where x.position <= 20 order by x.interestId, x.position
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
