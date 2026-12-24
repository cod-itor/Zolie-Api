package com.example.zolieapi;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;

import com.example.zolieapi.model.User;
import com.example.zolieapi.repository.UserRepository;
import com.example.zolieapi.service.IdentityService;
import com.jayway.jsonpath.JsonPath;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

@SpringBootTest(properties = "zolie.auth.dev-tokens-enabled=true")
@AutoConfigureMockMvc
class EmailUniquenessTest {

    private static final String API = "/api/v1";

    private final String run = UUID.randomUUID().toString().substring(0, 8);

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private UserRepository userRepository;

    @MockitoBean
    private IdentityService identityService;

    @Test
    void secondFirebaseUidWithTheSameEmailIsRefusedAndTheOtherAccountIsNotLeaked() throws Exception {
        String name = "dup" + run;
        User existing = existing("other-uid-" + run, name + "@dev.zolie.local", "owner" + run);
        when(identityService.signInMethods(anyString())).thenReturn(List.of("google.com"));
        try {
            MvcResult result = sync(name, "newname" + run);

            assertThat(result.getResponse().getStatus()).isEqualTo(409);
            String body = body(result);
            assertThat((String) JsonPath.read(body, "$.code")).isEqualTo("EMAIL_ALREADY_REGISTERED");
            assertThat((String) JsonPath.read(body, "$.message"))
                    .isEqualTo("This email already has a Zolie account. Log in with your password or an email code instead.");
            assertThat(JsonPath.<List<String>>read(body, "$.signInMethods")).containsExactly("google.com");
            assertThat(body).doesNotContain(existing.getUsername());
            assertThat(userRepository.findByFirebaseUid("dev-" + name)).isEmpty();
        } finally {
            userRepository.delete(existing);
        }
    }

    @Test
    void sameEmailInAnyCaseIsRefusedAndSignInMethodsAreOmittedWhenUnknown() throws Exception {
        String name = "case" + run;
        User existing = existing("other-case-" + run, (name + "@DEV.zolie.local"), "owner2" + run);
        when(identityService.signInMethods(anyString())).thenReturn(List.of());
        try {
            MvcResult result = sync(name, "newname2" + run);

            assertThat(result.getResponse().getStatus()).isEqualTo(409);
            assertThat((String) JsonPath.read(body(result), "$.code")).isEqualTo("EMAIL_ALREADY_REGISTERED");
            assertThat(body(result)).doesNotContain("signInMethods");
        } finally {
            userRepository.delete(existing);
        }
    }

    @Test
    void anEmailThatIsFreeStillSignsUp() throws Exception {
        String name = "free" + run;

        MvcResult result = sync(name, name);

        assertThat(result.getResponse().getStatus()).isEqualTo(200);
        userRepository.findByFirebaseUid("dev-" + name).ifPresent(userRepository::delete);
    }

    private User existing(String firebaseUid, String email, String username) {
        return userRepository.save(User.builder().firebaseUid(firebaseUid).email(email).username(username)
                .displayName(username).dateOfBirth(LocalDate.of(1995, 5, 5)).termsAcceptedAt(Instant.now()).build());
    }

    private MvcResult sync(String devName, String username) throws Exception {
        MockHttpServletRequestBuilder builder = request(HttpMethod.POST, API + "/me/sync")
                .header(HttpHeaders.AUTHORIZATION, "Bearer dev:" + devName)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"username\":\"%s\",\"displayName\":\"%s\",\"dateOfBirth\":\"1998-04-12\",\"termsAccepted\":true}"
                        .formatted(username, username));
        return mockMvc.perform(builder).andReturn();
    }

    private static String body(MvcResult result) throws Exception {
        return result.getResponse().getContentAsString(StandardCharsets.UTF_8);
    }
}
