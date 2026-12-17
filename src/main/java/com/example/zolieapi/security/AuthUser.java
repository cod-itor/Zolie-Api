package com.example.zolieapi.security;

import java.util.UUID;

public record AuthUser(String firebaseUid, String email, boolean admin, UUID userId, boolean suspended,
                       boolean deactivated) {

    public AuthUser(String firebaseUid, String email, boolean admin, UUID userId, boolean suspended) {
        this(firebaseUid, email, admin, userId, suspended, false);
    }

    public boolean isSynced() {
        return userId != null;
    }
}
