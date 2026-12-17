package com.example.zolieapi.dto.response;

import java.time.Instant;
import java.util.Map;

public record AdminStatsResponse(
        long openReports,
        Map<String, Long> openReportsByReason,
        long newUsersToday,
        long newUsers7d,
        long activeUsers24h,
        long postsToday,
        Instant generatedAt
) {
}
