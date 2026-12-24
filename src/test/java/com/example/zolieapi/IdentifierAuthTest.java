package com.example.zolieapi;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.example.zolieapi.model.User;
import com.example.zolieapi.repository.UserRepository;
import com.example.zolieapi.service.EmailService;
import com.example.zolieapi.service.EmailService.EmailMessage;
import com.example.zolieapi.service.IdentityService;
import com.jayway.jsonpath.JsonPath;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

@SpringBootTest(properties = "zolie.auth.dev-tokens-enabled=true")
@AutoConfigureMockMvc
class IdentifierAuthTest {

    private static final String API = "/api/v1";
    private static final Pattern CODE = Pattern.compile("Your Zolie [a-z ]+ code: (\\d{6})");
    private static final AtomicInteger NEXT_IP = new AtomicInteger(1);

    private final List<UUID> createdUsers = new ArrayList<>();

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private UserRepository userRepository;

    @MockitoBean
    private IdentityService identityService;

    @MockitoBean
    private EmailService emailService;

    @AfterEach
    void deleteUsers() {
        userRepository.deleteAllById(createdUsers);
        createdUsers.clear();
    }

    @Test
    void passwordLoginByUsernameReturnsAToken() throws Exception {
        String username = username("pw");
        String email = username + "@example.com";
        createUser(username, email);
        when(identityService.verifyPassword(email, "right-password")).thenReturn(Optional.of("uid-pw"));
        when(identityService.createCustomToken("uid-pw")).thenReturn("token-pw");

        MvcResult result = passwordLogin(username, "right-password");

        assertThat(result.getResponse().getStatus()).isEqualTo(200);
        assertThat((String) JsonPath.read(body(result), "$.customToken")).isEqualTo("token-pw");
    }

    @Test
    void passwordLoginAcceptsAtSignAndUpperCaseUsername() throws Exception {
        String username = username("case");
        String email = username + "@example.com";
        createUser(username, email);
        when(identityService.verifyPassword(email, "right-password")).thenReturn(Optional.of("uid-case"));
        when(identityService.createCustomToken("uid-case")).thenReturn("token-case");

        assertThat(passwordLogin("@" + username.toUpperCase(), "right-password").getResponse().getStatus()).isEqualTo(200);
    }

    @Test
    void passwordLoginByEmailWorksInAnyCase() throws Exception {
        String email = username("mail") + "@example.com";
        when(identityService.verifyPassword(email, "right-password")).thenReturn(Optional.of("uid-mail"));
        when(identityService.createCustomToken("uid-mail")).thenReturn("token-mail");

        MvcResult result = passwordLogin(email.toUpperCase(), "right-password");

        assertThat(result.getResponse().getStatus()).isEqualTo(200);
        assertThat((String) JsonPath.read(body(result), "$.customToken")).isEqualTo("token-mail");
    }

    @Test
    void wrongPasswordAndUnknownUsernameGiveTheSameAnswer() throws Exception {
        String username = username("same");
        createUser(username, username + "@example.com");

        MvcResult wrongPassword = passwordLogin(username, "wrong-password");
        MvcResult unknown = passwordLogin(username("nobody"), "wrong-password");

        assertThat(wrongPassword.getResponse().getStatus()).isEqualTo(401);
        assertThat(unknown.getResponse().getStatus()).isEqualTo(401);
        assertThat((String) JsonPath.read(body(wrongPassword), "$.code")).isEqualTo("INVALID_CREDENTIALS");
        assertThat(body(unknown)).isEqualTo(body(wrongPassword));
        verify(identityService, never()).createCustomToken(anyString());
    }

    @Test
    void phoneStyleAccountsCannotUsePasswordLogin() throws Exception {
        String username = username("phone");
        String internal = username + "@phone.zolie.app";
        createUser(username, internal);
        when(identityService.verifyPassword(anyString(), anyString())).thenReturn(Optional.of("uid-phone"));

        MvcResult byUsername = passwordLogin(username, "any-password");
        MvcResult byEmail = passwordLogin(internal, "any-password");

        assertThat(byUsername.getResponse().getStatus()).isEqualTo(401);
        assertThat(byEmail.getResponse().getStatus()).isEqualTo(401);
        assertThat((String) JsonPath.read(body(byUsername), "$.code")).isEqualTo("INVALID_CREDENTIALS");
        verify(identityService, never()).verifyPassword(anyString(), anyString());
    }

    @Test
    void passwordLoginIsLimitedPerIdentifier() throws Exception {
        String username = username("rate");
        createUser(username, username + "@example.com");

        for (int i = 0; i < 10; i++) {
            assertThat(passwordLogin(username, "wrong-" + i).getResponse().getStatus()).isEqualTo(401);
        }
        MvcResult blocked = passwordLogin(username, "wrong-again");

        assertThat(blocked.getResponse().getStatus()).isEqualTo(429);
        assertThat((String) JsonPath.read(body(blocked), "$.code")).isEqualTo("RATE_LIMITED");
        assertThat(blocked.getResponse().getHeader("Retry-After")).isNotNull();
    }

    @Test
    void rateLimitIgnoresCaseOfTheIdentifier() throws Exception {
        String username = username("rcase");
        for (int i = 0; i < 10; i++) {
            passwordLogin(i % 2 == 0 ? username : username.toUpperCase(), "wrong");
        }

        assertThat(passwordLogin("@" + username, "wrong").getResponse().getStatus()).isEqualTo(429);
    }

    @Test
    void codeGoesToTheAccountEmailAndLoginByUsernameWorks() throws Exception {
        String username = username("code");
        String email = username + "@example.com";
        createUser(username, email);
        when(identityService.findUidByEmail(email)).thenReturn(Optional.of("uid-code"));
        when(identityService.createCustomToken("uid-" + username)).thenReturn("token-code");

        MvcResult sent = postJson("/auth/email-codes", "{\"identifier\":\"" + username + "\",\"purpose\":\"login\"}");
        assertThat(sent.getResponse().getStatus()).isEqualTo(202);
        String code = lastCode(email);

        MvcResult ok = postJson("/auth/email-codes/login", "{\"identifier\":\"" + username + "\",\"code\":\"" + code + "\"}");
        assertThat(ok.getResponse().getStatus()).isEqualTo(200);
        assertThat((String) JsonPath.read(body(ok), "$.customToken")).isEqualTo("token-code");
    }

    @Test
    void emailCodeLoginUsesTheUidThatOwnsTheProfileEvenWhenFirebaseHasADuplicate() throws Exception {
        String username = username("dup");
        String email = username + "@example.com";
        createUser(username, email);
        when(identityService.findOrCreateVerifiedUser(email)).thenReturn("uid-new-duplicate");
        when(identityService.createCustomToken("uid-" + username)).thenReturn("token-owner");

        postJson("/auth/email-codes", "{\"identifier\":\"" + email + "\",\"purpose\":\"login\"}");
        String code = lastCode(email);
        MvcResult ok = postJson("/auth/email-codes/login", "{\"identifier\":\"" + email + "\",\"code\":\"" + code + "\"}");

        assertThat(ok.getResponse().getStatus()).isEqualTo(200);
        assertThat((String) JsonPath.read(body(ok), "$.customToken")).isEqualTo("token-owner");
        verify(identityService, never()).findOrCreateVerifiedUser(anyString());
        verify(identityService).markEmailVerified("uid-" + username);
    }

    @Test
    void unknownUsernameLooksLikeSuccessThenFailsWithInvalidCode() throws Exception {
        String username = username("ghost");

        MvcResult sent = postJson("/auth/email-codes", "{\"identifier\":\"" + username + "\",\"purpose\":\"login\"}");
        assertThat(sent.getResponse().getStatus()).isEqualTo(202);
        verify(emailService, never()).send(any());

        MvcResult login = postJson("/auth/email-codes/login", "{\"identifier\":\"" + username + "\",\"code\":\"123456\"}");
        assertThat(login.getResponse().getStatus()).isEqualTo(422);
        assertThat((String) JsonPath.read(body(login), "$.code")).isEqualTo("INVALID_CODE");
        verify(identityService, never()).createCustomToken(anyString());
    }

    @Test
    void oldEmailFieldStillWorks() throws Exception {
        String email = username("alias") + "@example.com";
        when(identityService.findOrCreateVerifiedUser(email)).thenReturn("uid-alias");
        when(identityService.createCustomToken("uid-alias")).thenReturn("token-alias");

        assertThat(postJson("/auth/email-codes", "{\"email\":\"" + email + "\",\"purpose\":\"login\"}")
                .getResponse().getStatus()).isEqualTo(202);
        String code = lastCode(email);

        MvcResult ok = postJson("/auth/email-codes/login", "{\"email\":\"" + email + "\",\"code\":\"" + code + "\"}");
        assertThat(ok.getResponse().getStatus()).isEqualTo(200);
        assertThat((String) JsonPath.read(body(ok), "$.customToken")).isEqualTo("token-alias");
    }

    @Test
    void passwordResetByUsernameUsesTheRightUid() throws Exception {
        String username = username("reset");
        String email = username + "@example.com";
        createUser(username, email);
        when(identityService.findUidByEmail(email)).thenReturn(Optional.of("uid-wrong-duplicate"));

        assertThat(postJson("/auth/email-codes", "{\"identifier\":\"" + username + "\",\"purpose\":\"reset_password\"}")
                .getResponse().getStatus()).isEqualTo(202);
        String code = lastCode(email);

        MvcResult result = postJson("/auth/password-reset",
                "{\"identifier\":\"" + username + "\",\"code\":\"" + code + "\",\"newPassword\":\"a-new-password\"}");

        assertThat(result.getResponse().getStatus()).isEqualTo(204);
        verify(identityService).setPassword("uid-" + username, "a-new-password");
        verify(identityService).revokeSessions("uid-" + username);
    }

    @Test
    void passwordResetForUnknownUsernameSendsNothing() throws Exception {
        String username = username("nouser");

        MvcResult sent = postJson("/auth/email-codes", "{\"identifier\":\"" + username + "\",\"purpose\":\"reset_password\"}");

        assertThat(sent.getResponse().getStatus()).isEqualTo(202);
        verify(emailService, never()).send(any());
    }

    @Test
    void successfulLoginResetsTheFailureCount() throws Exception {
        String username = username("reset9");
        String email = username + "@example.com";
        createUser(username, email);
        when(identityService.verifyPassword(email, "right-password")).thenReturn(Optional.of("uid-r9"));
        when(identityService.createCustomToken("uid-r9")).thenReturn("token-r9");

        for (int i = 0; i < 9; i++) {
            assertThat(passwordLogin(username, "wrong-" + i).getResponse().getStatus()).isEqualTo(401);
        }
        assertThat(passwordLogin(username, "right-password").getResponse().getStatus()).isEqualTo(200);
        for (int i = 0; i < 10; i++) {
            assertThat(passwordLogin(username, "wrong-again-" + i).getResponse().getStatus()).isEqualTo(401);
        }
        assertThat(passwordLogin(username, "wrong-last").getResponse().getStatus()).isEqualTo(429);
    }

    @Test
    void manySuccessfulLoginsAreNeverLimited() throws Exception {
        String username = username("many");
        String email = username + "@example.com";
        createUser(username, email);
        when(identityService.verifyPassword(email, "right-password")).thenReturn(Optional.of("uid-many"));
        when(identityService.createCustomToken("uid-many")).thenReturn("token-many");

        for (int i = 0; i < 15; i++) {
            assertThat(passwordLogin(username, "right-password").getResponse().getStatus()).isEqualTo(200);
        }
    }

    @Test
    void resolveLoginNoLongerExists() throws Exception {
        MvcResult result = mockMvc.perform(post(API + "/auth/resolve-login")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"username\":\"someone\"}")).andReturn();

        assertThat(result.getResponse().getStatus()).isEqualTo(401);
    }

    private void createUser(String username, String email) {
        User saved = userRepository.save(User.builder()
                .firebaseUid("uid-" + username)
                .email(email)
                .username(username)
                .displayName(username)
                .dateOfBirth(LocalDate.of(1995, 5, 5))
                .termsAcceptedAt(Instant.now())
                .build());
        createdUsers.add(saved.getId());
    }

    private MvcResult passwordLogin(String identifier, String password) throws Exception {
        return postJson("/auth/password-login",
                "{\"identifier\":\"" + identifier + "\",\"password\":\"" + password + "\"}");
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
        return "10.1." + (n / 256 % 256) + "." + (n % 256);
    }

    private static String username(String prefix) {
        return prefix + UUID.randomUUID().toString().replace("-", "").substring(0, 10);
    }

    private static String body(MvcResult result) throws Exception {
        return result.getResponse().getContentAsString(StandardCharsets.UTF_8);
    }
}
