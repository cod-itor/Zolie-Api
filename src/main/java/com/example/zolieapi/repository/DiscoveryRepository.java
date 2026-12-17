package com.example.zolieapi.repository;

import com.example.zolieapi.model.Post;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;

public interface DiscoveryRepository extends Repository<Post, UUID> {

    String ANCHOR = " cast(:anchor as timestamptz) ";

    String HOME_POINT = """
             (select coalesce(
                 (select hp.location from places hp join users hu on hu.id = :viewer
                  where hu.city is not null and hp.location is not null
                    and (lower(hp.name_en) = lower(trim(hu.city)) or hp.name_km = trim(hu.city))
                  order by (hp.type in ('city', 'province')) desc, hp.is_popular desc limit 1),
                 (select hp.location from user_favorite_places hf join places hp on hp.id = hf.place_id
                  where hf.user_id = :viewer and hp.location is not null order by hf.position limit 1))) \
            """;

    String NEAR_PLACES = " select np.id from places np where ST_DWithin(np.location, " + HOME_POINT + ", 40000) ";

    String NEAR_OR_POPULAR_PLACES = " select np.id from places np where case when " + HOME_POINT
            + " is null then np.is_popular else ST_DWithin(np.location, " + HOME_POINT + ", 40000) end ";

    String MY_INTERESTS = """
             mine as (
                select coalesce(array_agg(interest_id), '{}') as interests from user_interests where user_id = :viewer
            ),
            followed as (
                select followed_id as id from follows
                where follower_id = :viewer and status = 'accepted' and coalesce(accepted_at, created_at) <=\
            """ + ANCHOR + "), ";

    String OVERLAP = " least(cardinality(array(select unnest(coalesce(s.interest_ids, '{}')) "
            + "intersect select unnest(m.interests))), 3) ";

    String DIVERSIFIED = """
            select id, author_id as authorId, cast(extract(epoch from created_at) * 1000000 as bigint) as createdMicros
            from ranked
            order by base - 0.4 * (row_number() over (partition by author_id order by base desc, id desc) - 1) desc, id desc
            limit 600
            """;

    @Query(value = "with " + MY_INTERESTS + """
            tags as (
                select hashtag_id from hashtag_follows where user_id = :viewer and created_at <=\
            """ + ANCHOR + """
                union
                select ph.hashtag_id from post_likes l join post_hashtags ph on ph.post_id = l.post_id
                where l.user_id = :viewer and l.created_at <=\
            """ + ANCHOR + " and l.created_at > " + ANCHOR + " - interval '30 days' " + """
            ),
            near as (\
            """ + NEAR_PLACES + """
            ),
            candidates as (
                (select x.id from (select id from followed union all select cast(:viewer as uuid)) f
                 cross join lateral (
                     select p.id, p.created_at from posts p
                     where p.author_id = f.id and p.deleted_at is null and p.created_at <=\
            """ + ANCHOR + " and p.created_at > " + ANCHOR + " - interval '14 days' " + """
                     order by p.created_at desc limit 30) x
                 order by x.created_at desc limit 300)
                union
                (select s.post_id from post_scores s where s.is_public and s.created_at <=\
            """ + ANCHOR + """
                 order by s.score desc limit 300)
                union
                (select s.post_id from post_scores s, mine m
                 where s.is_public and s.interest_ids && m.interests and s.created_at <=\
            """ + ANCHOR + " and s.created_at > " + ANCHOR + " - interval '7 days' " + """
                 order by s.score desc limit :interestLimit)
                union
                (select x.post_id from tags t
                 cross join lateral (
                     select ph.post_id, ph.created_at from post_hashtags ph
                     where ph.hashtag_id = t.hashtag_id and ph.created_at <=\
            """ + ANCHOR + " and ph.created_at > " + ANCHOR + " - interval '14 days' " + """
                     order by ph.created_at desc limit 50) x
                 order by x.created_at desc limit 150)
                union
                (select s.post_id from post_scores s
                 where s.is_public and s.place_id in (select id from near) and s.created_at <=\
            """ + ANCHOR + """
                 order by s.score desc limit 100)
                union
                (select s.post_id from post_scores s where s.is_public and s.created_at <=\
            """ + ANCHOR + """
                 order by s.engagement desc limit 100)
                union
                (select p.id from posts p join users pa on pa.id = p.author_id
                 where p.deleted_at is null and p.visibility = 'public' and pa.account_type = 'public'
                   and pa.status = 'active' and p.created_at <=\
            """ + ANCHOR + """
                 order by p.created_at desc limit 100)
            ),
            ranked as (
                select p.id, p.author_id, p.created_at,
                    least(coalesce(s.score, 0), 3.0)
                    + case when p.author_id = :viewer then 1.0
                           when p.author_id in (select id from followed) then 3.5 else 0 end
                    + 0.6 *\
            """ + OVERLAP + """
                    + case when exists (select 1 from post_hashtags th where th.post_id = p.id
                                        and th.hashtag_id in (select hashtag_id from tags)) then 1.2 else 0 end
                    + case when p.place_id in (select id from near) then 0.8 else 0 end
                    + 1.5 * exp(greatest(-extract(epoch from\
            """ + ANCHOR + """
            - p.created_at) / 43200.0, -50))
                    - case when exists (select 1 from post_views v where v.post_id = p.id and v.viewer_id = :viewer
                                        and v.viewed_at <\
            """ + ANCHOR + """
            ) then 2.0 else 0 end as base
                from candidates c cross join lateral (select * from posts cp where cp.id = c.id offset 0) p
                join users a on a.id = p.author_id
                left join post_scores s on s.post_id = p.id cross join mine m
                where p.deleted_at is null and p.created_at <=\
            """ + ANCHOR + " and " + VisibilitySql.CAN_SEE_POST + PostRepository.NOT_HIDDEN + " and "
            + VisibilitySql.POSTS_NOT_MUTED + ")" + DIVERSIFIED,
            nativeQuery = true)
    List<RankedRow> rankPostsForYou(UUID viewer, Instant anchor, int interestLimit);

    @Query(value = "with " + MY_INTERESTS + """
            tags as (
                select hashtag_id from hashtag_follows where user_id = :viewer and created_at <=\
            """ + ANCHOR + """
                union
                select rh.hashtag_id from reel_likes l join reel_hashtags rh on rh.reel_id = l.reel_id
                where l.user_id = :viewer and l.created_at <=\
            """ + ANCHOR + " and l.created_at > " + ANCHOR + " - interval '30 days' " + """
            ),
            candidates as (
                (select x.id from followed f
                 cross join lateral (
                     select r.id, r.created_at from reels r
                     where r.author_id = f.id and r.deleted_at is null and r.status = 'ready' and r.created_at <=\
            """ + ANCHOR + " and r.created_at > " + ANCHOR + " - interval '14 days' " + """
                     order by r.created_at desc limit 20) x
                 order by x.created_at desc limit 200)
                union
                (select s.reel_id from reel_scores s where s.is_public and s.created_at <=\
            """ + ANCHOR + """
                 order by s.score desc limit 300)
                union
                (select s.reel_id from reel_scores s, mine m
                 where s.is_public and s.interest_ids && m.interests and s.created_at <=\
            """ + ANCHOR + " and s.created_at > " + ANCHOR + " - interval '14 days' " + """
                 order by s.score desc limit :interestLimit)
                union
                (select x.reel_id from tags t
                 cross join lateral (
                     select rh.reel_id, rh.created_at from reel_hashtags rh
                     where rh.hashtag_id = t.hashtag_id and rh.created_at <=\
            """ + ANCHOR + " and rh.created_at > " + ANCHOR + " - interval '14 days' " + """
                     order by rh.created_at desc limit 40) x
                 order by x.created_at desc limit 100)
                union
                (select s.reel_id from reel_scores s where s.is_public and s.created_at <=\
            """ + ANCHOR + """
                 order by s.engagement desc limit 100)
                union
                (select r.id from reels r join users ra on ra.id = r.author_id
                 where r.deleted_at is null and r.status = 'ready' and r.visibility = 'public'
                   and ra.account_type = 'public' and ra.status = 'active' and r.created_at <=\
            """ + ANCHOR + """
                 order by r.created_at desc limit 100)
            ),
            ranked as (
                select r.id, r.author_id, r.created_at,
                    least(coalesce(s.score, 0), 5.0)
                    + case when r.author_id in (select id from followed) then 2.5 else 0 end
                    + 0.6 *\
            """ + OVERLAP + """
                    + case when exists (select 1 from reel_hashtags th where th.reel_id = r.id
                                        and th.hashtag_id in (select hashtag_id from tags)) then 1.0 else 0 end
                    + 1.0 * exp(greatest(-extract(epoch from\
            """ + ANCHOR + """
            - r.created_at) / 86400.0, -50))
                    - coalesce((select case when v.completed then 3.0 else 1.0 end from reel_views v
                                where v.reel_id = r.id and v.viewer_id = :viewer and v.first_viewed_at <\
            """ + ANCHOR + """
            ), 0)
                    - case when r.author_id = :viewer then 3.0 else 0 end as base
                from candidates c cross join lateral (select * from reels cr where cr.id = c.id offset 0) r
                join users a on a.id = r.author_id
                left join reel_scores s on s.reel_id = r.id cross join mine m
                where r.deleted_at is null and r.status = 'ready' and r.created_at <=\
            """ + ANCHOR + " and " + VisibilitySql.CAN_SEE_REEL + " and " + VisibilitySql.POSTS_NOT_MUTED + ")"
            + DIVERSIFIED,
            nativeQuery = true)
    List<RankedRow> rankReelsForYou(UUID viewer, Instant anchor, int interestLimit);

    @Query(value = """
            select x.* from (select followed_id as id from follows where follower_id = :viewer and status = 'accepted'
                             union all select cast(:viewer as uuid)) f
            cross join lateral (
                select p.*""" + PostRepository.VISIBLE + PostRepository.NOT_HIDDEN + " and " + VisibilitySql.POSTS_NOT_MUTED
            + " and p.author_id = f.id " + PostRepository.PAGE + """
            ) x
            order by x.created_at desc, x.id desc limit :limit
            """, nativeQuery = true)
    List<Post> findFollowingFeed(UUID viewer, Instant time, UUID id, int limit);

    @Query(value = "select p.*" + PostRepository.VISIBLE + PostRepository.NOT_HIDDEN + " and " + VisibilitySql.POSTS_NOT_MUTED
            + " and a.account_type = 'public' and p.visibility = 'public' and p.place_id in ("
            + NEAR_OR_POPULAR_PLACES + ")" + PostRepository.PAGE, nativeQuery = true)
    List<Post> findNearbyFeed(UUID viewer, Instant time, UUID id, int limit);

    @Query(value = "select p.*" + PostRepository.VISIBLE + PostRepository.NOT_HIDDEN
            + " and a.account_type = 'public' and p.visibility = 'public' and p.place_id = :placeId "
            + PostRepository.PAGE, nativeQuery = true)
    List<Post> findByPlace(UUID placeId, UUID viewer, Instant time, UUID id, int limit);

    @Query(value = """
            select kind, id, authorId from (
                (select 'post' as kind, p.id as id, p.author_id as authorId,
                        2 * ln(1 + s.velocity) + 0.5 * s.score as trend
                 from post_scores s join posts p on p.id = s.post_id join users a on a.id = p.author_id
                 where s.is_public and (:interest = 0 or s.interest_ids @> array[cast(:interest as smallint)])
                   and s.created_at <=\
            """ + ANCHOR + " and s.created_at > " + ANCHOR + " - interval '30 days' " + """
                   and p.deleted_at is null and p.author_id <> :viewer and
            """ + VisibilitySql.CAN_SEE_POST + PostRepository.NOT_HIDDEN + " and " + VisibilitySql.POSTS_NOT_MUTED + """
                 order by s.velocity desc, s.score desc limit 200)
                union all
                (select 'reel' as kind, r.id as id, r.author_id as authorId,
                        2 * ln(1 + s.velocity) + 0.5 * s.score as trend
                 from reel_scores s join reels r on r.id = s.reel_id join users a on a.id = r.author_id
                 where s.is_public and (:interest = 0 or s.interest_ids @> array[cast(:interest as smallint)])
                   and s.created_at <=\
            """ + ANCHOR + " and s.created_at > " + ANCHOR + " - interval '30 days' " + """
                   and r.deleted_at is null and r.status = 'ready' and r.author_id <> :viewer and
            """ + VisibilitySql.CAN_SEE_REEL + " and " + VisibilitySql.POSTS_NOT_MUTED + """
                 order by s.velocity desc, s.score desc limit 200)
            ) trending
            order by trend desc, id desc
            """, nativeQuery = true)
    List<ExploreRow> rankExplore(UUID viewer, int interest, Instant anchor);

    @Query(value = """
            select i.id as id, i.name_en as nameEn, i.name_km as nameKm, count(x.interest_id) as total
            from interests i
            left join (
                select unnest(interest_ids) as interest_id from post_scores
                where is_public and created_at > now() - interval '7 days'
                union all
                select unnest(interest_ids) from reel_scores
                where is_public and created_at > now() - interval '7 days'
            ) x on x.interest_id = i.id
            group by i.id, i.name_en, i.name_km
            order by exists (select 1 from user_interests ui where ui.user_id = :viewer and ui.interest_id = i.id) desc,
                     count(x.interest_id) desc, i.id
            """, nativeQuery = true)
    List<InterestCountRow> countInterests(UUID viewer);

    @Query(value = "select cast(extract(epoch from now()) * 1000000 as bigint)", nativeQuery = true)
    long currentMicros();

    default Instant currentTime() {
        return Instant.EPOCH.plus(currentMicros(), ChronoUnit.MICROS);
    }

    interface RankedRow {

        UUID getId();

        UUID getAuthorId();

        Long getCreatedMicros();
    }

    interface ExploreRow {

        String getKind();

        UUID getId();

        UUID getAuthorId();
    }

    interface InterestCountRow {

        Integer getId();

        String getNameEn();

        String getNameKm();

        long getTotal();
    }
}
