package com.example.zolieapi.repository;

import java.sql.Array;
import java.sql.Date;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.Arrays;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
@RequiredArgsConstructor
public class AccountDataRepository {

    public static final Instant FIRST = Instant.EPOCH;
    public static final UUID FIRST_ID = new UUID(0L, 0L);

    private static final String PAGE = " order by created_at, id limit :limit";

    private final NamedParameterJdbcTemplate jdbc;

    public enum Section {
        POSTS("""
                select * from (select p.id, p.type, p.text, p.visibility, p.like_count, p.comment_count,
                       p.created_at, p.updated_at
                from posts p where p.author_id = :userId and p.deleted_at is null) x
                where (created_at, id) > (:afterTime, :afterId)
                """),
        REELS("""
                select * from (select r.id, r.caption, r.visibility, r.video_id, r.thumbnail_id, r.like_count,
                       r.comment_count, r.view_count, r.created_at
                from reels r where r.author_id = :userId and r.deleted_at is null) x
                where (created_at, id) > (:afterTime, :afterId)
                """),
        COMMENTS("""
                select * from (select c.id, c.post_id, c.reel_id, c.parent_id, c.text, c.created_at
                from comments c where c.author_id = :userId and c.deleted_at is null) x
                where (created_at, id) > (:afterTime, :afterId)
                """),
        MESSAGES("""
                select * from (select m.id, m.conversation_id, m.type, m.text, m.media_id, m.shared_post_id,
                       m.shared_reel_id, m.created_at
                from messages m where m.sender_id = :userId and m.deleted_at is null) x
                where (created_at, id) > (:afterTime, :afterId)
                """),
        FOLLOWERS("""
                select * from (select u.id, u.username, u.display_name, f.created_at
                from follows f join users u on u.id = f.follower_id
                where f.followed_id = :userId and f.status = 'accepted') x
                where (created_at, id) > (:afterTime, :afterId)
                """),
        FOLLOWING("""
                select * from (select u.id, u.username, u.display_name, f.created_at
                from follows f join users u on u.id = f.followed_id
                where f.follower_id = :userId and f.status = 'accepted') x
                where (created_at, id) > (:afterTime, :afterId)
                """),
        SAVED("""
                select * from (
                    select s.post_id as id, 'post' as type, cast(null as varchar) as collection, s.created_at
                    from saved_posts s where s.user_id = :userId
                    union all
                    select s.reel_id, 'reel', cast(null as varchar), s.created_at
                    from saved_reels s where s.user_id = :userId
                    union all
                    select coalesce(i.post_id, i.reel_id), case when i.post_id is null then 'reel' else 'post' end,
                           c.name, i.added_at
                    from collection_items i join collections c on c.id = i.collection_id
                    where c.user_id = :userId) x
                where (created_at, id) > (:afterTime, :afterId)
                """),
        STORIES("""
                select * from (select s.id, s.media_id, s.text_content as text, s.text_background, s.audience,
                       s.shared_post_id, s.shared_reel_id, s.view_count, s.created_at, s.expires_at
                from stories s where s.author_id = :userId) x
                where (created_at, id) > (:afterTime, :afterId)
                """),
        STORY_REACTIONS("""
                select * from (select r.story_id as id, u.username as story_author, r.reaction, r.created_at,
                       r.updated_at
                from story_reactions r join stories s on s.id = r.story_id join users u on u.id = s.author_id
                where r.user_id = :userId) x
                where (created_at, id) > (:afterTime, :afterId)
                """),
        MUTED("""
                select * from (select u.id, u.username, u.display_name, m.mute_posts as posts,
                       m.mute_stories as stories, m.mute_notes as notes, m.created_at
                from mutes m join users u on u.id = m.muted_id where m.muter_id = :userId) x
                where (created_at, id) > (:afterTime, :afterId)
                """),
        RESTRICTED("""
                select * from (select u.id, u.username, u.display_name, r.created_at
                from restrictions r join users u on u.id = r.restricted_id where r.restricter_id = :userId) x
                where (created_at, id) > (:afterTime, :afterId)
                """);

        private final String sql;

        Section(String sql) {
            this.sql = sql;
        }
    }

    public List<Map<String, Object>> page(Section section, UUID userId, Instant afterTime, UUID afterId, int limit) {
        Map<String, Object> params = Map.of("userId", userId, "afterTime", Timestamp.from(afterTime),
                "afterId", afterId, "limit", limit);
        return jdbc.queryForList(section.sql + PAGE, params).stream().map(AccountDataRepository::clean).toList();
    }

    public Map<String, Object> profile(UUID userId) {
        return one("""
                select id, username, display_name, khmer_name, email, bio, website_url, city, date_of_birth,
                       account_type, verified, follower_count, following_count, post_count, created_at
                from users where id = :userId
                """, userId).orElseThrow();
    }

    public Optional<Map<String, Object>> notificationPreferences(UUID userId) {
        return one("""
                select follows, likes, comments, mentions, matches, messages, story_interactions, events, paused_until
                from notification_preferences where user_id = :userId
                """, userId);
    }

    public List<Map<String, Object>> interests(UUID userId) {
        return list("""
                select i.name_en, i.name_km from user_interests u join interests i on i.id = u.interest_id
                where u.user_id = :userId order by i.name_en
                """, userId);
    }

    public Optional<Map<String, Object>> datingProfile(UUID userId) {
        return one("""
                select status, bio, gender, looking_for, education, occupation, city, location_updated_at,
                       pref_genders, pref_min_age, pref_max_age, max_distance_km, show_age, show_city,
                       show_education, show_occupation, show_distance, created_at, updated_at
                from dating_profiles where user_id = :userId
                """, userId);
    }

    public List<Map<String, Object>> datingPromptAnswers(UUID userId) {
        return list("""
                select p.text_en as prompt, a.answer, a.position, a.created_at
                from dating_prompt_answers a join dating_prompts p on p.id = a.prompt_id
                where a.user_id = :userId order by a.position
                """, userId);
    }

    public Map<String, Object> hiddenWords(UUID userId) {
        Map<String, Object> hiddenWords = new LinkedHashMap<>();
        hiddenWords.put("words", jdbc.queryForList(
                "select word from hidden_words where user_id = :userId order by created_at, word",
                Map.of("userId", userId), String.class));
        hiddenWords.put("hideOffensive", jdbc.queryForObject(
                "select hide_offensive_words from users where id = :userId", Map.of("userId", userId), Boolean.class));
        return hiddenWords;
    }

    public List<Map<String, Object>> highlights(UUID userId) {
        return list("""
                select id, title, cover_media_id, cover_story_id, created_at, updated_at
                from highlights where owner_id = :userId order by updated_at desc, id desc
                """, userId);
    }

    public List<Map<String, Object>> highlightStories(UUID userId) {
        return list("""
                select hs.highlight_id, s.id, s.media_id, s.text_content as text, s.audience, s.shared_post_id,
                       s.shared_reel_id, s.created_at, hs.added_at
                from highlights h join highlight_stories hs on hs.highlight_id = h.id
                join stories s on s.id = hs.story_id
                where h.owner_id = :userId order by hs.highlight_id, s.created_at, s.id
                """, userId);
    }

    public List<MediaRow> postMedia(Collection<UUID> postIds) {
        if (postIds.isEmpty()) {
            return List.of();
        }
        return jdbc.query("""
                select pm.post_id, pm.position, m.id, m.object_key, m.kind, m.mime_type, m.size_bytes
                from post_media pm join media_assets m on m.id = pm.media_id
                where pm.post_id in (:postIds) and m.status = 'ready'
                order by pm.post_id, pm.position
                """, Map.of("postIds", postIds), (rs, row) -> new MediaRow(rs.getObject("post_id", UUID.class),
                rs.getObject("id", UUID.class), rs.getString("object_key"), rs.getString("kind"),
                rs.getString("mime_type"), rs.getObject("size_bytes") == null ? null : rs.getLong("size_bytes")));
    }

    private Optional<Map<String, Object>> one(String sql, UUID userId) {
        return list(sql, userId).stream().findFirst();
    }

    private List<Map<String, Object>> list(String sql, UUID userId) {
        return jdbc.queryForList(sql, Map.of("userId", userId)).stream().map(AccountDataRepository::clean).toList();
    }

    private static Map<String, Object> clean(Map<String, Object> row) {
        Map<String, Object> cleaned = new LinkedHashMap<>();
        row.forEach((column, value) -> cleaned.put(camelCase(column), plain(value)));
        return cleaned;
    }

    private static Object plain(Object value) {
        try {
            return switch (value) {
                case null -> null;
                case Timestamp timestamp -> timestamp.toInstant().toString();
                case Date date -> date.toLocalDate().toString();
                case UUID id -> id.toString();
                case Array array -> Arrays.stream((Object[]) array.getArray()).map(AccountDataRepository::plain).toList();
                case String text -> text;
                case Number number -> number;
                case Boolean flag -> flag;
                default -> value.toString();
            };
        } catch (SQLException e) {
            return null;
        }
    }

    private static String camelCase(String column) {
        StringBuilder name = new StringBuilder();
        boolean upper = false;
        for (char character : column.toCharArray()) {
            if (character == '_') {
                upper = true;
            } else {
                name.append(upper ? Character.toUpperCase(character) : character);
                upper = false;
            }
        }
        return name.toString();
    }

    public record MediaRow(UUID postId, UUID mediaId, String objectKey, String kind, String mimeType, Long sizeBytes) {
    }
}
