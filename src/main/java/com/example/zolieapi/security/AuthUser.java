package com.example.zolieapi.security;

import java.time.Instant;
import java.util.UUID;

public record AuthUser(String firebaseUid, String email, boolean admin, UUID userId, boolean suspended,
                       boolean deactivated, Instant authTime) {

    public AuthUser(String firebaseUid, String email, boolean admin, UUID userId, boolean suspended) {
        this(firebaseUid, email, admin, userId, suspended, false, null);
    }

    public AuthUser(String firebaseUid, String email, boolean admin, UUID userId, boolean suspended,
                    boolean deactivated) {
        this(firebaseUid, email, admin, userId, suspended, deactivated, null);
    }

    public boolean isSynced() {
        return userId != null;
    }
}
