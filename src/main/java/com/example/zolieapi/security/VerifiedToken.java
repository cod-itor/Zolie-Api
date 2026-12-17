package com.example.zolieapi.security;

import java.time.Instant;

public record VerifiedToken(String uid, String email, boolean admin, Instant authTime) {

    public VerifiedToken(String uid, String email, boolean admin) {
        this(uid, email, admin, null);
    }
}
