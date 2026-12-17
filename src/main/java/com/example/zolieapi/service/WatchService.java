package com.example.zolieapi.service;

import com.example.zolieapi.dto.request.WatchRequest;
import java.util.List;
import java.util.Set;
import java.util.UUID;

public interface WatchService {

    int MAX_WATCHED = 50;

    String POST = "post";

    String REEL = "reel";

    Set<Target> watch(UUID userId, String sessionId, WatchRequest request);

    void subscribed(String sessionId, String subscriptionId);

    void unsubscribed(String sessionId, String subscriptionId);

    void clear(String sessionId);

    boolean isWatched(Target target);

    List<Watcher> watchers(Target target);

    record Target(String type, UUID id) {
    }

    record Watcher(UUID userId, String sessionId) {
    }
}
