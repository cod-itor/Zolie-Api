package com.example.zolieapi.service.impl;

import com.example.zolieapi.dto.request.WatchRequest;
import com.example.zolieapi.exception.ApiException;
import com.example.zolieapi.repository.PostRepository;
import com.example.zolieapi.repository.ReelRepository;
import com.example.zolieapi.service.WatchService;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class WatchServiceImpl implements WatchService {

    private final PostRepository postRepository;
    private final ReelRepository reelRepository;

    private final Map<String, Session> sessions = new ConcurrentHashMap<>();
    private final Map<Target, Set<Watcher>> watchersByTarget = new ConcurrentHashMap<>();
    private final Map<String, String> subscriptions = new ConcurrentHashMap<>();

    @Override
    @Transactional(readOnly = true)
    public Set<Target> watch(UUID userId, String sessionId, WatchRequest request) {
        List<UUID> postIds = distinct(request == null ? null : request.posts());
        List<UUID> reelIds = distinct(request == null ? null : request.reels());
        if (postIds.size() + reelIds.size() > MAX_WATCHED) {
            throw ApiException.invalid("You can watch at most " + MAX_WATCHED + " posts and reels at once.");
        }
        Set<Target> targets = new HashSet<>();
        if (!postIds.isEmpty()) {
            postRepository.findVisibleIds(postIds, userId).forEach(id -> targets.add(new Target(POST, id)));
        }
        if (!reelIds.isEmpty()) {
            reelRepository.findVisibleIds(reelIds, userId).forEach(id -> targets.add(new Target(REEL, id)));
        }
        replace(sessionId, userId, targets);
        return Set.copyOf(targets);
    }

    @Override
    public void subscribed(String sessionId, String subscriptionId) {
        if (sessionId != null && subscriptionId != null) {
            subscriptions.put(sessionId, subscriptionId);
        }
    }

    @Override
    public void unsubscribed(String sessionId, String subscriptionId) {
        if (sessionId != null && subscriptionId != null && subscriptions.remove(sessionId, subscriptionId)) {
            clearWatches(sessionId);
        }
    }

    @Override
    public void clear(String sessionId) {
        if (sessionId == null) {
            return;
        }
        subscriptions.remove(sessionId);
        clearWatches(sessionId);
    }

    @Override
    public boolean isWatched(Target target) {
        Set<Watcher> watchers = watchersByTarget.get(target);
        return watchers != null && !watchers.isEmpty();
    }

    @Override
    public List<Watcher> watchers(Target target) {
        Set<Watcher> watchers = watchersByTarget.get(target);
        return watchers == null ? List.of() : List.copyOf(watchers);
    }

    private synchronized void replace(String sessionId, UUID userId, Set<Target> targets) {
        removeSession(sessionId);
        if (targets.isEmpty()) {
            return;
        }
        Watcher watcher = new Watcher(userId, sessionId);
        sessions.put(sessionId, new Session(userId, Set.copyOf(targets)));
        targets.forEach(target -> watchersByTarget.computeIfAbsent(target, key -> ConcurrentHashMap.newKeySet())
                .add(watcher));
    }

    private synchronized void clearWatches(String sessionId) {
        removeSession(sessionId);
    }

    private void removeSession(String sessionId) {
        Session previous = sessions.remove(sessionId);
        if (previous == null) {
            return;
        }
        Watcher watcher = new Watcher(previous.userId(), sessionId);
        previous.targets().forEach(target -> watchersByTarget.computeIfPresent(target, (key, watchers) -> {
            watchers.remove(watcher);
            return watchers.isEmpty() ? null : watchers;
        }));
    }

    private List<UUID> distinct(List<UUID> ids) {
        return ids == null ? List.of() : ids.stream().filter(Objects::nonNull).distinct().toList();
    }

    private record Session(UUID userId, Set<Target> targets) {
    }
}
