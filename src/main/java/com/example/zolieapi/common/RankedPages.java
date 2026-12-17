package com.example.zolieapi.common;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Iterator;
import java.util.LinkedList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.function.BiFunction;
import java.util.function.Function;
import java.util.stream.Collectors;
import lombok.experimental.UtilityClass;

@UtilityClass
public class RankedPages {

    private static final int MAX_RUN = 2;
    private static final UUID LAST_ID = new UUID(-1L, -1L);

    private static final Comparator<Cursor> DATABASE_ORDER = Comparator.comparing(Cursor::time)
            .thenComparing(cursor -> cursor.id().getMostSignificantBits(), Long::compareUnsigned)
            .thenComparing(cursor -> cursor.id().getLeastSignificantBits(), Long::compareUnsigned);

    public Cursor position(long createdMicros, UUID id) {
        return new Cursor(Instant.EPOCH.plus(createdMicros, ChronoUnit.MICROS), id);
    }

    public List<RankedItem> spreadAuthors(List<RankedItem> ranked) {
        LinkedList<RankedItem> pending = new LinkedList<>(ranked);
        List<RankedItem> spread = new ArrayList<>(ranked.size());
        while (!pending.isEmpty()) {
            RankedItem next = pending.getFirst();
            Iterator<RankedItem> candidates = pending.iterator();
            while (candidates.hasNext()) {
                RankedItem candidate = candidates.next();
                if (!endsWithRun(spread, candidate.authorId())) {
                    next = candidate;
                    break;
                }
            }
            pending.remove(next);
            spread.add(next);
        }
        return spread;
    }

    public <E, T> CursorPage<T> page(RankCursor from, int size, List<RankedItem> ranked,
                                     Function<E, UUID> idOf, Function<List<UUID>, List<E>> load,
                                     Function<E, Cursor> positionOf, BiFunction<Cursor, Integer, List<E>> older,
                                     Function<List<E>, List<T>> mapper) {
        int start = Math.min(from.offset(), ranked.size());
        int end = Math.min(start + size, ranked.size());
        List<UUID> ids = ranked.subList(start, end).stream().map(RankedItem::id).toList();
        List<E> items = new ArrayList<>(inOrder(ids, load.apply(ids), idOf));
        if (end < ranked.size()) {
            return new CursorPage<>(mapper.apply(items), RankCursor.ranked(from.anchor(), end));
        }
        Cursor oldest = ranked.stream().map(RankedItem::position).min(DATABASE_ORDER)
                .orElse(new Cursor(from.anchor(), LAST_ID));
        int missing = size - items.size();
        if (missing == 0) {
            return new CursorPage<>(mapper.apply(items), oldest.encode());
        }
        List<E> more = older.apply(oldest, missing + 1);
        boolean hasMore = more.size() > missing;
        List<E> fill = hasMore ? more.subList(0, missing) : more;
        items.addAll(fill);
        String next = hasMore ? positionOf.apply(fill.get(fill.size() - 1)).encode() : null;
        return new CursorPage<>(mapper.apply(items), next);
    }

    public <E> List<E> inOrder(List<UUID> ids, List<E> loaded, Function<E, UUID> idOf) {
        Map<UUID, E> byId = loaded.stream().collect(Collectors.toMap(idOf, Function.identity()));
        return ids.stream().map(byId::get).filter(Objects::nonNull).toList();
    }

    private boolean endsWithRun(List<RankedItem> spread, UUID authorId) {
        if (spread.size() < MAX_RUN) {
            return false;
        }
        return spread.subList(spread.size() - MAX_RUN, spread.size()).stream()
                .allMatch(item -> item.authorId().equals(authorId));
    }
}
