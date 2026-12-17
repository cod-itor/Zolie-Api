package com.example.zolieapi.service.event;

import com.example.zolieapi.service.WatchService;
import java.security.Principal;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.event.EventListener;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.messaging.SessionConnectedEvent;
import org.springframework.web.socket.messaging.SessionDisconnectEvent;
import org.springframework.web.socket.messaging.SessionSubscribeEvent;
import org.springframework.web.socket.messaging.SessionUnsubscribeEvent;

@Component
@RequiredArgsConstructor
public class SocketSessionListener {

    private static final String POSTS_DESTINATION = "/user/queue/posts";

    private final WatchService watchService;
    private final ApplicationEventPublisher eventPublisher;

    private final Map<UUID, Set<String>> sessionsByUser = new ConcurrentHashMap<>();

    @EventListener
    public void onConnected(SessionConnectedEvent event) {
        UUID userId = userId(event.getUser());
        String sessionId = StompHeaderAccessor.wrap(event.getMessage()).getSessionId();
        if (userId == null || sessionId == null) {
            return;
        }
        boolean[] first = {false};
        sessionsByUser.compute(userId, (key, sessions) -> {
            Set<String> current = sessions == null ? ConcurrentHashMap.newKeySet() : sessions;
            first[0] = current.isEmpty();
            current.add(sessionId);
            return current;
        });
        if (first[0]) {
            eventPublisher.publishEvent(new PresenceChangedEvent(userId, true));
        }
    }

    @EventListener
    public void onDisconnect(SessionDisconnectEvent event) {
        watchService.clear(event.getSessionId());
        UUID userId = userId(event.getUser());
        if (userId == null) {
            return;
        }
        boolean[] last = {false};
        sessionsByUser.computeIfPresent(userId, (key, sessions) -> {
            last[0] = sessions.remove(event.getSessionId()) && sessions.isEmpty();
            return sessions.isEmpty() ? null : sessions;
        });
        if (last[0]) {
            eventPublisher.publishEvent(new PresenceChangedEvent(userId, false));
        }
    }

    @EventListener
    public void onSubscribe(SessionSubscribeEvent event) {
        StompHeaderAccessor accessor = StompHeaderAccessor.wrap(event.getMessage());
        if (POSTS_DESTINATION.equals(accessor.getDestination())) {
            watchService.subscribed(accessor.getSessionId(), accessor.getSubscriptionId());
        }
    }

    @EventListener
    public void onUnsubscribe(SessionUnsubscribeEvent event) {
        StompHeaderAccessor accessor = StompHeaderAccessor.wrap(event.getMessage());
        watchService.unsubscribed(accessor.getSessionId(), accessor.getSubscriptionId());
    }

    private UUID userId(Principal principal) {
        if (principal == null) {
            return null;
        }
        try {
            return UUID.fromString(principal.getName());
        } catch (IllegalArgumentException e) {
            return null;
        }
    }
}
