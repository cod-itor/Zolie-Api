package com.example.zolieapi.repository;

import com.example.zolieapi.common.Reactions;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
@RequiredArgsConstructor
public class ActivityRepository {

    private static final String LIKES = """
            select 'like' as kind, 'post' as target_type, p.id as target_id, p.id as post_id,
                   cast(null as uuid) as reel_id, cast(null as uuid) as comment_id, l.reaction,
                   cast(null as varchar) as text, l.created_at
            from post_likes l join posts p on p.id = l.post_id join users a on a.id = p.author_id
            where l.user_id = :viewer and l.reaction = :like and p.deleted_at is null and
            """ + VisibilitySql.CAN_SEE_POST + """
            union all
            select 'like', 'reel', r.id, cast(null as uuid), r.id, cast(null as uuid), l.reaction,
                   cast(null as varchar), l.created_at
            from reel_likes l join reels r on r.id = l.reel_id join users a on a.id = r.author_id
            where l.user_id = :viewer and l.reaction = :like and r.deleted_at is null and r.status = 'ready' and
            """ + VisibilitySql.CAN_SEE_REEL + """
            union all
            select 'like', 'comment', c.id, c.post_id, c.reel_id, c.id, cast(null as varchar), c.text, l.created_at
            from comment_likes l join comments c on c.id = l.comment_id join users a on a.id = c.author_id
            where l.user_id = :viewer and c.deleted_at is null and
            """ + VisibilitySql.AUTHOR_ACTIVE + " and " + VisibilitySql.NOT_BLOCKED;

    private static final String REACTIONS = """
            select 'reaction' as kind, 'post' as target_type, p.id as target_id, p.id as post_id,
                   cast(null as uuid) as reel_id, cast(null as uuid) as comment_id, l.reaction,
                   cast(null as varchar) as text, l.created_at
            from post_likes l join posts p on p.id = l.post_id join users a on a.id = p.author_id
            where l.user_id = :viewer and l.reaction <> :like and p.deleted_at is null and
            """ + VisibilitySql.CAN_SEE_POST + """
            union all
            select 'reaction', 'reel', r.id, cast(null as uuid), r.id, cast(null as uuid), l.reaction,
                   cast(null as varchar), l.created_at
            from reel_likes l join reels r on r.id = l.reel_id join users a on a.id = r.author_id
            where l.user_id = :viewer and l.reaction <> :like and r.deleted_at is null and r.status = 'ready' and
            """ + VisibilitySql.CAN_SEE_REEL;

    private static final String COMMENTS = """
            select 'comment' as kind, 'comment' as target_type, c.id as target_id, c.post_id, c.reel_id,
                   c.id as comment_id, cast(null as varchar) as reaction, c.text, c.created_at
            from comments c
            left join posts p on p.id = c.post_id
            left join reels r on r.id = c.reel_id
            where c.author_id = :viewer and c.deleted_at is null
              and ((p.id is not null and p.deleted_at is null) or (r.id is not null and r.deleted_at is null))
            """;

    private final NamedParameterJdbcTemplate jdbc;

    public List<Row> findLikes(UUID viewer, Instant time, UUID id, int limit) {
        return page(LIKES, viewer, time, id, limit);
    }

    public List<Row> findReactions(UUID viewer, Instant time, UUID id, int limit) {
        return page(REACTIONS, viewer, time, id, limit);
    }

    public List<Row> findComments(UUID viewer, Instant time, UUID id, int limit) {
        return page(COMMENTS, viewer, time, id, limit);
    }

    private List<Row> page(String union, UUID viewer, Instant time, UUID id, int limit) {
        String sql = "select * from (" + union + ") x where (x.created_at, x.target_id) < (:time, :id)"
                + " order by x.created_at desc, x.target_id desc limit :limit";
        Map<String, Object> params = Map.of("viewer", viewer, "like", Reactions.DEFAULT,
                "time", Timestamp.from(time), "id", id, "limit", limit);
        return jdbc.query(sql, params, (rs, row) -> toRow(rs));
    }

    private Row toRow(ResultSet rs) throws SQLException {
        return new Row(rs.getString("kind"), rs.getString("target_type"), rs.getObject("target_id", UUID.class),
                rs.getObject("post_id", UUID.class), rs.getObject("reel_id", UUID.class),
                rs.getObject("comment_id", UUID.class), rs.getString("reaction"), rs.getString("text"),
                rs.getTimestamp("created_at").toInstant());
    }

    public record Row(String kind, String targetType, UUID targetId, UUID postId, UUID reelId, UUID commentId,
                      String reaction, String text, Instant createdAt) {
    }
}
