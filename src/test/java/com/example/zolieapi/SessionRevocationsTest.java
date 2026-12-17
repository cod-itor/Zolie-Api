package com.example.zolieapi;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.example.zolieapi.security.SessionRevocations;
import com.google.firebase.auth.AuthErrorCode;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseAuthException;
import com.google.firebase.auth.UserRecord;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class SessionRevocationsTest {

    private static final String UID = "uid-1";
    private static final long VALID_AFTER_SECONDS = 1_700_000_000L;

    private FirebaseAuth auth;
    private SessionRevocations revocations;

    @BeforeEach
    void setUp() throws Exception {
        auth = mock(FirebaseAuth.class);
        revocations = new SessionRevocations();
        stubValidAfter(VALID_AFTER_SECONDS);
    }

    @Test
    void tokenIssuedBeforeTheCutOffIsRevoked() {
        assertThat(revocations.isRevoked(auth, UID, VALID_AFTER_SECONDS - 1)).isTrue();
    }

    @Test
    void tokenIssuedAtOrAfterTheCutOffIsAccepted() {
        assertThat(revocations.isRevoked(auth, UID, VALID_AFTER_SECONDS)).isFalse();
        assertThat(revocations.isRevoked(auth, UID, VALID_AFTER_SECONDS + 100)).isFalse();
    }

    @Test
    void deletedUserIsRevoked() throws Exception {
        FirebaseAuthException error = authError(AuthErrorCode.USER_NOT_FOUND);
        when(auth.getUser(anyString())).thenThrow(error);

        assertThat(revocations.isRevoked(auth, "gone", VALID_AFTER_SECONDS + 100)).isTrue();
    }

    @Test
    void otherFirebaseErrorsFailOpen() throws Exception {
        FirebaseAuthException error = authError(AuthErrorCode.CERTIFICATE_FETCH_FAILED);
        when(auth.getUser(anyString())).thenThrow(error);

        assertThat(revocations.isRevoked(auth, "flaky", VALID_AFTER_SECONDS - 1000)).isFalse();
    }

    @Test
    void failedLookupIsNotCached() throws Exception {
        FirebaseAuthException error = authError(AuthErrorCode.CERTIFICATE_FETCH_FAILED);
        when(auth.getUser(anyString())).thenThrow(error);
        revocations.isRevoked(auth, "flaky", 1);
        revocations.isRevoked(auth, "flaky", 1);

        verify(auth, times(2)).getUser("flaky");
    }

    @Test
    void cacheAvoidsASecondLookupWithinTheWindow() throws Exception {
        revocations.isRevoked(auth, UID, VALID_AFTER_SECONDS);
        revocations.isRevoked(auth, UID, VALID_AFTER_SECONDS - 5);
        revocations.isRevoked(auth, UID, VALID_AFTER_SECONDS + 5);

        verify(auth, times(1)).getUser(UID);
    }

    @Test
    void forgetForcesAFreshRead() throws Exception {
        assertThat(revocations.isRevoked(auth, UID, VALID_AFTER_SECONDS + 10)).isFalse();

        stubValidAfter(VALID_AFTER_SECONDS + 1000);
        assertThat(revocations.isRevoked(auth, UID, VALID_AFTER_SECONDS + 10)).isFalse();

        revocations.forget(UID);
        assertThat(revocations.isRevoked(auth, UID, VALID_AFTER_SECONDS + 10)).isTrue();
        verify(auth, times(2)).getUser(UID);
    }

    @Test
    void cacheIsPerUser() throws Exception {
        revocations.isRevoked(auth, "a", 1);
        revocations.isRevoked(auth, "b", 1);

        verify(auth).getUser("a");
        verify(auth).getUser("b");
    }

    private void stubValidAfter(long seconds) throws Exception {
        UserRecord record = mock(UserRecord.class);
        when(record.getTokensValidAfterTimestamp()).thenReturn(seconds * 1000);
        when(auth.getUser(anyString())).thenReturn(record);
    }

    private static FirebaseAuthException authError(AuthErrorCode code) {
        FirebaseAuthException exception = mock(FirebaseAuthException.class);
        when(exception.getAuthErrorCode()).thenReturn(code);
        return exception;
    }
}
