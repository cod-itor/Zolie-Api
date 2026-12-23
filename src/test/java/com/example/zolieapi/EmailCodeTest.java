package com.example.zolieapi;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.example.zolieapi.exception.ApiException;
import com.example.zolieapi.exception.ErrorCode;
import com.example.zolieapi.security.AuthUser;
import com.example.zolieapi.security.RequestOrigin;
import com.example.zolieapi.service.EmailCodeService;
import com.example.zolieapi.service.EmailService;
import com.example.zolieapi.service.EmailService.EmailMessage;
import com.example.zolieapi.service.IdentityService;
import com.jayway.jsonpath.JsonPath;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

@SpringBootTest(properties = "zolie.auth.dev-tokens-enabled=true")
@AutoConfigureMockMvc
class EmailCodeTest {

    private static final String API = "/api/v1";
    private static final Pattern CODE = Pattern.compile("Your Zolie [a-z ]+ code: (\\d{6})");
    private static final AtomicInteger NEXT_IP = new AtomicInteger(1);

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private EmailCodeService emailCodeService;

    @MockitoBean
    private IdentityService identityService;

    @MockitoBean
    private EmailService emailService;

    @Test
    void loginCodeWorksOnceAndIsStoredHashed() throws Exception {
        String email = email("login");
        when(identityService.findOrCreateVerifiedUser(email)).thenReturn("uid-1");
        when(identityService.createCustomToken("uid-1")).thenReturn("custom-token-1");

        MvcResult sent = send(email, "login");
        assertThat(sent.getResponse().getStatus()).isEqualTo(202);
        assertThat((Integer) JsonPath.read(body(sent), "$.expiresInSeconds")).isEqualTo(600);
        assertThat((Integer) JsonPath.read(body(sent), "$.resendAfterSeconds")).isEqualTo(60);

        String code = lastCode(email);
        String storedHash = jdbc.queryForObject("select code_hash from email_codes where email = ?", String.class, email);
        assertThat(storedHash).isNotEqualTo(code).doesNotContain(code).hasSize(64);

        MvcResult ok = loginWith(email, code);
        assertThat(ok.getResponse().getStatus()).isEqualTo(200);
        assertThat((String) JsonPath.read(body(ok), "$.customToken")).isEqualTo("custom-token-1");

        MvcResult again = loginWith(email, code);
        assertThat(again.getResponse().getStatus()).isEqualTo(422);
        assertThat(errorCode(again)).isEqualTo("INVALID_CODE");
    }

    @Test
    void resendWithinSixtySecondsIsRateLimited() throws Exception {
        String email = email("resend");
        assertThat(send(email, "login").getResponse().getStatus()).isEqualTo(202);

        MvcResult second = send(email, "login");
        assertThat(second.getResponse().getStatus()).isEqualTo(429);
        assertThat(errorCode(second)).isEqualTo("RATE_LIMITED");
        assertThat(second.getResponse().getHeader("Retry-After")).isNotNull();
        assertThat(Long.parseLong(second.getResponse().getHeader("Retry-After"))).isBetween(1L, 60L);
    }

    @Test
    void wrongCodeCountsDownThenLocksEvenForTheRightCode() throws Exception {
        String email = email("wrong");
        send(email, "login");
        String code = lastCode(email);
        String wrong = code.equals("000000") ? "111111" : "000000";

        MvcResult first = loginWith(email, wrong);
        assertThat(first.getResponse().getStatus()).isEqualTo(422);
        assertThat(errorCode(first)).isEqualTo("INVALID_CODE");
        assertThat(message(first)).contains("4 tries left");

        for (int i = 0; i < 3; i++) {
            assertThat(errorCode(loginWith(email, wrong))).isEqualTo("INVALID_CODE");
        }

        MvcResult fifth = loginWith(email, wrong);
        assertThat(fifth.getResponse().getStatus()).isEqualTo(429);
        assertThat(errorCode(fifth)).isEqualTo("TOO_MANY_ATTEMPTS");

        MvcResult rightCode = loginWith(email, code);
        assertThat(rightCode.getResponse().getStatus()).isEqualTo(429);
        assertThat(errorCode(rightCode)).isEqualTo("TOO_MANY_ATTEMPTS");
        verify(identityService, never()).createCustomToken(anyString());
    }

    @Test
    void expiredCodeIsRefused() throws Exception {
        String email = email("expired");
        send(email, "login");
        String code = lastCode(email);
        jdbc.update("update email_codes set expires_at = now() - interval '1 minute' where email = ?", email);

        MvcResult result = loginWith(email, code);
        assertThat(result.getResponse().getStatus()).isEqualTo(422);
        assertThat(errorCode(result)).isEqualTo("CODE_EXPIRED");
    }

    @Test
    void newCodeReplacesTheOldOne() throws Exception {
        String email = email("replace");
        when(identityService.findOrCreateVerifiedUser(email)).thenReturn("uid-2");
        when(identityService.createCustomToken("uid-2")).thenReturn("custom-token-2");
        send(email, "login");
        String oldCode = lastCode(email);
        jdbc.update("update email_codes set created_at = now() - interval '2 minutes' where email = ?", email);

        assertThat(send(email, "login").getResponse().getStatus()).isEqualTo(202);
        String newCode = lastCode(email);
        assertThat(jdbc.queryForObject(
                "select count(*) from email_codes where email = ? and consumed_at is null", Integer.class, email)).isEqualTo(1);

        if (!oldCode.equals(newCode)) {
            MvcResult old = loginWith(email, oldCode);
            assertThat(old.getResponse().getStatus()).isEqualTo(422);
            assertThat(errorCode(old)).isEqualTo("INVALID_CODE");
        }
        assertThat(loginWith(email, newCode).getResponse().getStatus()).isEqualTo(200);
    }

    @Test
    void passwordResetForUnknownEmailLooksSuccessfulButSendsNothing() throws Exception {
        String email = email("nobody");
        when(identityService.findUidByEmail(email)).thenReturn(Optional.empty());

        MvcResult result = send(email, "reset_password");

        assertThat(result.getResponse().getStatus()).isEqualTo(202);
        verify(emailService, never()).send(any());
    }

    @Test
    void passwordResetWithTheRightCodeSetsPasswordAndRevokesSessions() throws Exception {
        String email = email("reset");
        when(identityService.findUidByEmail(email)).thenReturn(Optional.of("uid-3"));

        assertThat(send(email, "reset_password").getResponse().getStatus()).isEqualTo(202);
        String code = lastCode(email);

        MvcResult shortPassword = resetWith(email, code, "short");
        assertThat(shortPassword.getResponse().getStatus()).isEqualTo(400);
        verify(identityService, never()).setPassword(anyString(), anyString());

        MvcResult ok = resetWith(email, code, "a-new-password");
        assertThat(ok.getResponse().getStatus()).isEqualTo(204);
        verify(identityService).setPassword("uid-3", "a-new-password");
        verify(identityService).revokeSessions("uid-3");

        assertThat(resetWith(email, code, "another-password").getResponse().getStatus()).isEqualTo(422);
    }

    @Test
    void checkingAResetCodeKeepsItUsableAndWrongChecksCountDown() throws Exception {
        String email = email("check");
        when(identityService.findUidByEmail(email)).thenReturn(Optional.of("uid-5"));
        send(email, "reset_password");
        String code = lastCode(email);
        String wrong = code.equals("000000") ? "111111" : "000000";

        MvcResult bad = checkWith(email, wrong);
        assertThat(bad.getResponse().getStatus()).isEqualTo(422);
        assertThat(errorCode(bad)).isEqualTo("INVALID_CODE");
        assertThat(message(bad)).contains("4 tries left");

        assertThat(checkWith(email, code).getResponse().getStatus()).isEqualTo(204);
        assertThat(checkWith(email, code).getResponse().getStatus()).isEqualTo(204);
        verify(identityService, never()).setPassword(anyString(), anyString());

        assertThat(resetWith(email, code, "a-new-password").getResponse().getStatus()).isEqualTo(204);
        verify(identityService).setPassword("uid-5", "a-new-password");
        assertThat(checkWith(email, code).getResponse().getStatus()).isEqualTo(422);
    }

    @Test
    void loginCodeCannotBeUsedToResetAPassword() throws Exception {
        String email = email("purpose");
        when(identityService.findUidByEmail(email)).thenReturn(Optional.of("uid-4"));
        send(email, "login");
        String code = lastCode(email);

        MvcResult result = resetWith(email, code, "a-new-password");

        assertThat(result.getResponse().getStatus()).isEqualTo(422);
        assertThat(errorCode(result)).isEqualTo("INVALID_CODE");
        verify(identityService, never()).setPassword(anyString(), anyString());
    }

    @Test
    void publicEndpointRejectsVerifyEmailPurposeAndBadEmails() throws Exception {
        assertThat(send(email("verify"), "verify_email").getResponse().getStatus()).isEqualTo(400);
        assertThat(send(email("other"), "something_else").getResponse().getStatus()).isEqualTo(400);
        assertThat(send("not-an-email", "login").getResponse().getStatus()).isEqualTo(400);
        verify(emailService, never()).send(any());
    }

    @Test
    void emailFailureReturns503AndDoesNotBlockARetry() throws Exception {
        String email = email("down");
        doThrow(new RuntimeException("provider down")).when(emailService).send(any());

        MvcResult failed = send(email, "login");
        assertThat(failed.getResponse().getStatus()).isEqualTo(503);
        assertThat(errorCode(failed)).isEqualTo("EMAIL_UNAVAILABLE");
        assertThat(jdbc.queryForObject("select count(*) from email_codes where email = ?", Integer.class, email)).isZero();

        org.mockito.Mockito.doNothing().when(emailService).send(any());
        assertThat(send(email, "login").getResponse().getStatus()).isEqualTo(202);
        assertThat(lastCode(email)).hasSize(6);
    }

    @Test
    void devUserCannotVerifyAnEmail() throws Exception {
        MvcResult result = mockMvc.perform(post(API + "/me/email-verification")
                .header("Authorization", "Bearer dev:ec" + UUID.randomUUID().toString().substring(0, 8))
                .with(request -> {
                    request.setRemoteAddr(nextIp());
                    return request;
                })).andReturn();

        assertThat(result.getResponse().getStatus()).isEqualTo(422);
        verify(emailService, never()).send(any());
    }

    @Test
    void verificationHappyPathMarksTheEmailVerified() {
        String email = email("verified");
        AuthUser user = new AuthUser("uid-" + UUID.randomUUID(), email, false, null, false);
        when(identityService.isEmailVerified(user.firebaseUid())).thenReturn(false);

        assertThat(emailCodeService.requestVerification(user, new RequestOrigin(nextIp(), "JUnit")).expiresInSeconds()).isEqualTo(600);
        String code = lastCode(email);

        ApiException wrong = org.junit.jupiter.api.Assertions.assertThrows(ApiException.class,
                () -> emailCodeService.confirmVerification(user, code.equals("000000") ? "111111" : "000000", new RequestOrigin(nextIp(), "JUnit")));
        assertThat(wrong.getCode()).isEqualTo(ErrorCode.INVALID_CODE);
        verify(identityService, never()).markEmailVerified(anyString());

        emailCodeService.confirmVerification(user, code, new RequestOrigin(nextIp(), "JUnit"));
        verify(identityService).markEmailVerified(user.firebaseUid());
    }

    @Test
    void alreadyVerifiedEmailCannotAskForACode() {
        AuthUser user = new AuthUser("uid-" + UUID.randomUUID(), email("already"), false, null, false);
        when(identityService.isEmailVerified(user.firebaseUid())).thenReturn(true);

        ApiException error = org.junit.jupiter.api.Assertions.assertThrows(ApiException.class,
                () -> emailCodeService.requestVerification(user, new RequestOrigin(nextIp(), "JUnit")));

        assertThat(error.getCode()).isEqualTo(ErrorCode.RULE_VIOLATION);
        verify(emailService, never()).send(any());
    }

    private MvcResult send(String email, String purpose) throws Exception {
        return postJson("/auth/email-codes", "{\"identifier\":\"" + email + "\",\"purpose\":\"" + purpose + "\"}");
    }

    private MvcResult loginWith(String email, String code) throws Exception {
        return postJson("/auth/email-codes/login", "{\"identifier\":\"" + email + "\",\"code\":\"" + code + "\"}");
    }

    private MvcResult checkWith(String email, String code) throws Exception {
        return postJson("/auth/password-reset/check", "{\"identifier\":\"" + email + "\",\"code\":\"" + code + "\"}");
    }

    private MvcResult resetWith(String email, String code, String password) throws Exception {
        return postJson("/auth/password-reset",
                "{\"identifier\":\"" + email + "\",\"code\":\"" + code + "\",\"newPassword\":\"" + password + "\"}");
    }

    private MvcResult postJson(String path, String json) throws Exception {
        return mockMvc.perform(post(API + path)
                .contentType(MediaType.APPLICATION_JSON)
                .content(json)
                .with(request -> {
                    request.setRemoteAddr(nextIp());
                    return request;
                })).andReturn();
    }

    private String lastCode(String email) {
        ArgumentCaptor<EmailMessage> captor = ArgumentCaptor.forClass(EmailMessage.class);
        verify(emailService, atLeastOnce()).send(captor.capture());
        List<EmailMessage> mine = captor.getAllValues().stream().filter(m -> email.equals(m.to())).toList();
        assertThat(mine).isNotEmpty();
        Matcher matcher = CODE.matcher(mine.get(mine.size() - 1).subject());
        assertThat(matcher.matches()).isTrue();
        return matcher.group(1);
    }

    private static String nextIp() {
        int n = NEXT_IP.getAndIncrement();
        return "10." + (n / 65536 % 256) + "." + (n / 256 % 256) + "." + (n % 256);
    }

    private static String email(String prefix) {
        return prefix + "-" + UUID.randomUUID().toString().substring(0, 8) + "@example.com";
    }

    private static String body(MvcResult result) throws Exception {
        return result.getResponse().getContentAsString(StandardCharsets.UTF_8);
    }

    private static String errorCode(MvcResult result) throws Exception {
        return JsonPath.read(body(result), "$.code");
    }

    private static String message(MvcResult result) throws Exception {
        return JsonPath.read(body(result), "$.message");
    }
}
