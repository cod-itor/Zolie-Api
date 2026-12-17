package com.example.zolieapi.security;

import com.google.firebase.auth.AuthErrorCode;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseAuthException;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Slf4j
@Component
public class SessionRevocations {

    private static final long CACHE_MILLIS = Duration.ofSeconds(60).toMillis();

    private final Map<String, Entry> entries = new ConcurrentHashMap<>();

    public boolean isRevoked(FirebaseAuth auth, String uid, long issuedAtSeconds) {
        long now = System.currentTimeMillis();
        Entry entry = entries.get(uid);
        if (entry == null || now - entry.fetchedAt() > CACHE_MILLIS) {
            try {
                entry = new Entry(auth.getUser(uid).getTokensValidAfterTimestamp(), now);
            } catch (FirebaseAuthException e) {
                if (e.getAuthErrorCode() == AuthErrorCode.USER_NOT_FOUND) {
                    return true;
                }
                log.warn("Could not check whether sessions were revoked: {}", e.getAuthErrorCode());
                return false;
            }
            entries.put(uid, entry);
        }
        return issuedAtSeconds * 1000 < entry.validAfterMillis();
    }

    public void forget(String uid) {
        entries.remove(uid);
    }

    @Scheduled(fixedDelay = 300_000)
    public void evictExpired() {
        long now = System.currentTimeMillis();
        entries.values().removeIf(entry -> now - entry.fetchedAt() > CACHE_MILLIS);
    }

    private record Entry(long validAfterMillis, long fetchedAt) {
    }
}
