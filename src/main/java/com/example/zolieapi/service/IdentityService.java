package com.example.zolieapi.service;

import java.util.Optional;

public interface IdentityService {

    void requireAvailable();

    Optional<String> findUidByEmail(String email);

    Optional<String> verifyPassword(String email, String password);

    String findOrCreateVerifiedUser(String email);

    String createCustomToken(String uid);

    void setPassword(String uid, String password);

    boolean isEmailVerified(String uid);

    void markEmailVerified(String uid);

    void revokeSessions(String uid);
}
