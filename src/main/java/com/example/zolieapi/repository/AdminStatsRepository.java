package com.example.zolieapi.repository;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
@RequiredArgsConstructor
public class AdminStatsRepository {

    private final NamedParameterJdbcTemplate jdbc;

    public Map<String, Long> openReportsByReason() {
        Map<String, Long> counts = new LinkedHashMap<>();
        jdbc.query("select reason, count(*) as total from reports where status = 'open' group by reason order by total desc, reason",
                Map.of(), rs -> {
                    counts.put(rs.getString("reason"), rs.getLong("total"));
                });
        return counts;
    }

    public long countUsersCreatedSince(Instant since) {
        return count("select count(*) from users where created_at >= :since", since);
    }

    public long countUsersActiveSince(Instant since) {
        return count("select count(*) from users where last_active_at >= :since", since);
    }

    public long countPostsCreatedSince(Instant since) {
        return count("select count(*) from posts where created_at >= :since and deleted_at is null", since);
    }

    private long count(String sql, Instant since) {
        Long total = jdbc.queryForObject(sql, Map.of("since", Timestamp.from(since)), Long.class);
        return total == null ? 0 : total;
    }
}
