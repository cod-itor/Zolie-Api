package com.example.zolieapi.repository;

import com.example.zolieapi.model.Hashtag;
import java.util.Collection;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

public interface HashtagRepository extends JpaRepository<Hashtag, UUID> {

    List<Hashtag> findByTagIn(Collection<String> tags);

    @Modifying
    @Query(value = "insert into hashtags (tag) values (:tag) on conflict do nothing", nativeQuery = true)
    void insertIfAbsent(String tag);

    @Modifying
    @Query(value = "delete from post_hashtags where post_id = :postId", nativeQuery = true)
    void clearPost(UUID postId);

    @Modifying
    @Query(value = "insert into post_hashtags (post_id, hashtag_id) values (:postId, :hashtagId) on conflict do nothing",
            nativeQuery = true)
    void tagPost(UUID postId, UUID hashtagId);

    @Modifying
    @Query(value = "insert into reel_hashtags (reel_id, hashtag_id) values (:reelId, :hashtagId) on conflict do nothing",
            nativeQuery = true)
    void tagReel(UUID reelId, UUID hashtagId);

    String PUBLIC_USES = """
            (select ph.hashtag_id, ph.created_at from post_hashtags ph
                 join posts p on p.id = ph.post_id join users a on a.id = p.author_id
                 where p.deleted_at is null and p.visibility = 'public'
                   and a.account_type = 'public' and a.status = 'active'
             union all
             select rh.hashtag_id, rh.created_at from reel_hashtags rh
                 join reels r on r.id = rh.reel_id join users a on a.id = r.author_id
                 where r.deleted_at is null and r.status = 'ready' and r.visibility = 'public'
                   and a.account_type = 'public' and a.status = 'active') uses \
            """;

    @Query(value = "select h.tag as tag, count(*) as total from hashtags h join " + PUBLIC_USES + """
             on uses.hashtag_id = h.id
            where uses.created_at >= now() - interval '7 days'
            group by h.tag order by count(*) desc, h.tag limit :limit
            """, nativeQuery = true)
    List<TagCountRow> findTrending(int limit);

    @Query(value = "select h.tag as tag, count(*) as total from hashtags h join " + PUBLIC_USES + """
             on uses.hashtag_id = h.id
            where h.tag ilike :pattern escape '\\'
            group by h.tag order by count(*) desc, h.tag limit :limit
            """, nativeQuery = true)
    List<TagCountRow> search(String pattern, int limit);

    @Modifying
    @Query(value = """
            insert into hashtag_follows (user_id, hashtag_id)
            select :userId, h.id from hashtags h where h.tag = :tag
            on conflict do nothing
            """, nativeQuery = true)
    int follow(UUID userId, String tag);

    @Modifying
    @Query(value = """
            delete from hashtag_follows where user_id = :userId
              and hashtag_id in (select id from hashtags where tag = :tag)
            """, nativeQuery = true)
    int unfollow(UUID userId, String tag);

    @Query(value = "select count(*) from hashtag_follows where user_id = :userId", nativeQuery = true)
    long countFollowed(UUID userId);

    @Query(value = """
            select h.tag as tag,
                   (select count(*) from post_hashtags ph join posts p on p.id = ph.post_id join users a on a.id = p.author_id
                    where ph.hashtag_id = h.id and p.deleted_at is null and p.visibility = 'public'
                      and a.account_type = 'public' and a.status = 'active') as total
            from hashtag_follows f join hashtags h on h.id = f.hashtag_id
            where f.user_id = :userId
            order by f.created_at desc, h.tag limit :limit
            """, nativeQuery = true)
    List<TagCountRow> findFollowed(UUID userId, int limit);

    interface TagCountRow {

        String getTag();

        long getTotal();
    }
}
