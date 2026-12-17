package com.example.zolieapi.repository;

import com.example.zolieapi.model.Post;
import java.util.UUID;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;

public interface ScoreRepository extends Repository<Post, UUID> {

    String ACTIVE_AUTHOR = " a.status = 'active' and a.deleted_at is null ";

    @Modifying
    @Query(value = "set local statement_timeout = '120s'", nativeQuery = true)
    void allowLongStatement();

    @Query(value = "select pg_try_advisory_xact_lock(hashtextextended('discovery-scores', 0))", nativeQuery = true)
    boolean tryLock();

    @Modifying
    @Query(value = """
            with recent as (
                select p.id, p.author_id, p.created_at, p.place_id, p.like_count, p.comment_count, p.share_count,
                       (p.visibility = 'public' and a.account_type = 'public') as is_public
                from posts p join users a on a.id = p.author_id
                where p.deleted_at is null and p.created_at > now() - interval '30 days' and
            """ + ACTIVE_AUTHOR + """
            ),
            evergreen as (
                select p.id, p.author_id, p.created_at, p.place_id, p.like_count, p.comment_count, p.share_count,
                       true as is_public
                from posts p join users a on a.id = p.author_id
                where p.deleted_at is null and p.created_at <= now() - interval '30 days'
                  and p.visibility = 'public' and a.account_type = 'public' and
            """ + ACTIVE_AUTHOR + """
                order by p.like_count + 3 * p.comment_count + 5 * p.share_count desc
                limit 500
            ),
            candidates as (select * from recent union all select * from evergreen),
            saves as (
                select s.post_id, count(*) as total,
                       count(*) filter (where s.created_at > now() - interval '48 hours') as fresh
                from saved_posts s where s.post_id in (select id from candidates) group by s.post_id
            ),
            views as (
                select v.post_id, count(*) as total,
                       count(*) filter (where v.viewed_at > now() - interval '48 hours') as fresh
                from post_views v where v.post_id in (select id from candidates) group by v.post_id
            ),
            likes as (
                select l.post_id, count(*) as fresh from post_likes l
                where l.created_at > now() - interval '48 hours' group by l.post_id
            ),
            replies as (
                select c.post_id, count(*) as fresh from comments c
                where c.created_at > now() - interval '48 hours' and c.post_id is not null and c.deleted_at is null
                group by c.post_id
            ),
            tagged as (
                select ph.post_id, array_agg(distinct ih.interest_id) as ids
                from post_hashtags ph join hashtags h on h.id = ph.hashtag_id
                join interest_hashtags ih on ih.tag = h.tag
                where ph.post_id in (select id from candidates) group by ph.post_id
            ),
            author_interests as (
                select ui.user_id, array_agg(ui.interest_id) as ids from user_interests ui
                where ui.user_id in (select author_id from candidates) group by ui.user_id
            ),
            measured as (
                select c.id, c.author_id, c.created_at, c.is_public, c.place_id,
                       array(select distinct x from unnest(coalesce(t.ids, '{}') || coalesce(ai.ids, '{}')) x order by x)
                           as interest_ids,
                       c.like_count + 3 * c.comment_count + 5 * c.share_count
                           + 4 * coalesce(s.total, 0) + 0.2 * coalesce(v.total, 0) as engagement,
                       coalesce(l.fresh, 0) + 3 * coalesce(r.fresh, 0)
                           + 4 * coalesce(s.fresh, 0) + 0.2 * coalesce(v.fresh, 0) as velocity
                from candidates c
                left join saves s on s.post_id = c.id
                left join views v on v.post_id = c.id
                left join likes l on l.post_id = c.id
                left join replies r on r.post_id = c.id
                left join tagged t on t.post_id = c.id
                left join author_interests ai on ai.user_id = c.author_id
            )
            insert into post_scores (post_id, author_id, created_at, is_public, place_id, interest_ids,
                                     engagement, velocity, score, updated_at)
            select id, author_id, created_at, is_public, place_id, interest_ids, engagement, velocity,
                   ln(1 + greatest(engagement, 0)) * exp(greatest(-extract(epoch from now() - created_at) / 259200.0, -50))
                       + ln(1 + greatest(velocity, 0)),
                   now()
            from measured
            on conflict (post_id) do update set
                author_id = excluded.author_id, created_at = excluded.created_at, is_public = excluded.is_public,
                place_id = excluded.place_id, interest_ids = excluded.interest_ids,
                engagement = excluded.engagement, velocity = excluded.velocity, score = excluded.score,
                updated_at = excluded.updated_at
            """, nativeQuery = true)
    int refreshPostScores();

    @Modifying
    @Query(value = "delete from post_scores where updated_at < now()", nativeQuery = true)
    int removeStalePostScores();

    @Modifying
    @Query(value = """
            with recent as (
                select r.id, r.author_id, r.created_at, r.duration_ms, r.like_count, r.comment_count, r.share_count,
                       r.view_count, (r.visibility = 'public' and a.account_type = 'public') as is_public
                from reels r join users a on a.id = r.author_id
                where r.deleted_at is null and r.status = 'ready' and r.created_at > now() - interval '30 days' and
            """ + ACTIVE_AUTHOR + """
            ),
            evergreen as (
                select r.id, r.author_id, r.created_at, r.duration_ms, r.like_count, r.comment_count, r.share_count,
                       r.view_count, true as is_public
                from reels r join users a on a.id = r.author_id
                where r.deleted_at is null and r.status = 'ready' and r.created_at <= now() - interval '30 days'
                  and r.visibility = 'public' and a.account_type = 'public' and
            """ + ACTIVE_AUTHOR + """
                order by r.like_count + 3 * r.comment_count + 5 * r.share_count + 0.05 * r.view_count desc
                limit 300
            ),
            candidates as (select * from recent union all select * from evergreen),
            saves as (
                select s.reel_id, count(*) as total,
                       count(*) filter (where s.created_at > now() - interval '48 hours') as fresh
                from saved_reels s where s.reel_id in (select id from candidates) group by s.reel_id
            ),
            watch as (
                select v.reel_id, count(*) as viewers,
                       sum(least(v.watched_ms::float8 / greatest(c.duration_ms, 1), 1.0)) as ratio_sum,
                       count(*) filter (where v.completed) as completions,
                       count(*) filter (where v.last_viewed_at > now() - interval '48 hours') as fresh
                from reel_views v join candidates c on c.id = v.reel_id group by v.reel_id
            ),
            likes as (
                select l.reel_id, count(*) as fresh from reel_likes l
                where l.created_at > now() - interval '48 hours' group by l.reel_id
            ),
            replies as (
                select c.reel_id, count(*) as fresh from comments c
                where c.created_at > now() - interval '48 hours' and c.reel_id is not null and c.deleted_at is null
                group by c.reel_id
            ),
            tagged as (
                select rh.reel_id, array_agg(distinct ih.interest_id) as ids
                from reel_hashtags rh join hashtags h on h.id = rh.hashtag_id
                join interest_hashtags ih on ih.tag = h.tag
                where rh.reel_id in (select id from candidates) group by rh.reel_id
            ),
            author_interests as (
                select ui.user_id, array_agg(ui.interest_id) as ids from user_interests ui
                where ui.user_id in (select author_id from candidates) group by ui.user_id
            ),
            measured as (
                select c.id, c.author_id, c.created_at, c.is_public,
                       array(select distinct x from unnest(coalesce(t.ids, '{}') || coalesce(ai.ids, '{}')) x order by x)
                           as interest_ids,
                       c.like_count + 3 * c.comment_count + 5 * c.share_count
                           + 4 * coalesce(s.total, 0) + 0.05 * c.view_count as engagement,
                       coalesce(l.fresh, 0) + 3 * coalesce(r.fresh, 0)
                           + 4 * coalesce(s.fresh, 0) + 0.5 * coalesce(w.fresh, 0) as velocity,
                       (coalesce(w.ratio_sum, 0) + 1.5) / (coalesce(w.viewers, 0) + 5) as watch_ratio,
                       (coalesce(w.completions, 0) + 1.0) / (coalesce(w.viewers, 0) + 5) as completion_rate
                from candidates c
                left join saves s on s.reel_id = c.id
                left join watch w on w.reel_id = c.id
                left join likes l on l.reel_id = c.id
                left join replies r on r.reel_id = c.id
                left join tagged t on t.reel_id = c.id
                left join author_interests ai on ai.user_id = c.author_id
            )
            insert into reel_scores (reel_id, author_id, created_at, is_public, interest_ids, engagement, velocity,
                                     watch_ratio, completion_rate, score, updated_at)
            select id, author_id, created_at, is_public, interest_ids, engagement, velocity, watch_ratio, completion_rate,
                   (ln(1 + greatest(engagement, 0)) * exp(greatest(-extract(epoch from now() - created_at) / 259200.0, -50))
                       + ln(1 + greatest(velocity, 0))) * (0.5 + watch_ratio + completion_rate),
                   now()
            from measured
            on conflict (reel_id) do update set
                author_id = excluded.author_id, created_at = excluded.created_at, is_public = excluded.is_public,
                interest_ids = excluded.interest_ids, engagement = excluded.engagement, velocity = excluded.velocity,
                watch_ratio = excluded.watch_ratio, completion_rate = excluded.completion_rate,
                score = excluded.score, updated_at = excluded.updated_at
            """, nativeQuery = true)
    int refreshReelScores();

    @Modifying
    @Query(value = "delete from reel_scores where updated_at < now()", nativeQuery = true)
    int removeStaleReelScores();
}
