package com.example.zolieapi.common;

import com.example.zolieapi.exception.ApiException;
import com.example.zolieapi.exception.ErrorCode;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Base64;
import java.util.function.Supplier;

public record RankCursor(Instant anchor, int offset, Cursor after) {

    private static final String RANKED = "r_";
    private static final int MAX_OFFSET = 10_000;

    public static RankCursor decode(String encoded, Supplier<Instant> now) {
        if (encoded == null || encoded.isBlank()) {
            return new RankCursor(now.get(), 0, null);
        }
        String raw = raw(encoded);
        if (!raw.startsWith(RANKED)) {
            return new RankCursor(null, 0, Cursor.decode(encoded));
        }
        try {
            String[] parts = raw.substring(RANKED.length()).split("_", 2);
            Instant anchor = Instant.EPOCH.plus(Long.parseLong(parts[0]), ChronoUnit.MICROS);
            int offset = Integer.parseInt(parts[1]);
            if (offset < 0 || offset > MAX_OFFSET || anchor.isAfter(Instant.now().plus(1, ChronoUnit.DAYS))) {
                throw new IllegalArgumentException("cursor out of range");
            }
            return new RankCursor(anchor, offset, null);
        } catch (RuntimeException e) {
            throw new ApiException(ErrorCode.VALIDATION_FAILED, "cursor is not valid");
        }
    }

    public static String ranked(Instant anchor, int offset) {
        String raw = RANKED + ChronoUnit.MICROS.between(Instant.EPOCH, anchor) + "_" + offset;
        return Base64.getUrlEncoder().withoutPadding().encodeToString(raw.getBytes(StandardCharsets.UTF_8));
    }

    public boolean isRanked() {
        return after == null;
    }

    private static String raw(String encoded) {
        try {
            return new String(Base64.getUrlDecoder().decode(encoded), StandardCharsets.UTF_8);
        } catch (IllegalArgumentException e) {
            throw new ApiException(ErrorCode.VALIDATION_FAILED, "cursor is not valid");
        }
    }
}
