package com.example.zolieapi;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;

import com.jayway.jsonpath.JsonPath;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

@SpringBootTest(properties = "zolie.auth.dev-tokens-enabled=true")
@AutoConfigureMockMvc
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class SmallContractsTest {

    private static final String API = "/api/v1";
    private static final AtomicInteger NEXT_IP = new AtomicInteger(1);

    private final String run = UUID.randomUUID().toString().substring(0, 8);

    private String syncedUser;

    @Autowired
    private MockMvc mockMvc;

    @AfterAll
    void cleanUp() throws Exception {
        if (syncedUser != null) {
            call(syncedUser, HttpMethod.DELETE, "/me", null);
        }
    }

    @Test
    void availabilityReasonIsNullForAFreeName() throws Exception {
        MvcResult result = availability("free" + run);

        assertThat(result.getResponse().getStatus()).isEqualTo(200);
        assertThat((Boolean) JsonPath.read(body(result), "$.available")).isTrue();
        assertThat((Object) JsonPath.read(body(result), "$.reason")).isNull();
    }

    @Test
    void availabilityReasonSaysInvalid() throws Exception {
        for (String bad : new String[] {"ab", "has-dash", "bad@name", "a".repeat(31)}) {
            MvcResult result = availability(bad);
            assertThat((Boolean) JsonPath.read(body(result), "$.available")).as(bad).isFalse();
            assertThat((String) JsonPath.read(body(result), "$.reason")).as(bad).isEqualTo("invalid");
        }
    }

    @Test
    void availabilityReasonSaysReserved() throws Exception {
        MvcResult result = availability("Admin");

        assertThat((Boolean) JsonPath.read(body(result), "$.available")).isFalse();
        assertThat((String) JsonPath.read(body(result), "$.reason")).isEqualTo("reserved");
    }

    @Test
    void availabilityReasonSaysTaken() throws Exception {
        String user = "taken" + run;
        MvcResult signUp = call(user, HttpMethod.POST, "/me/sync",
                "{\"username\":\"%s\",\"displayName\":\"%s\",\"dateOfBirth\":\"1998-04-12\",\"termsAccepted\":true}"
                        .formatted(user, user));
        assertThat(signUp.getResponse().getStatus()).isEqualTo(200);
        syncedUser = user;

        MvcResult result = availability(user);

        assertThat((Boolean) JsonPath.read(body(result), "$.available")).isFalse();
        assertThat((String) JsonPath.read(body(result), "$.reason")).isEqualTo("taken");
    }

    @Test
    void deletingAnAccountThatHasNoProfileYetReturns204() throws Exception {
        MvcResult result = call("noprofile" + run, HttpMethod.DELETE, "/me", null);

        assertThat(result.getResponse().getStatus()).isEqualTo(204);
    }

    @Test
    void deletingWithoutATokenIsRefused() throws Exception {
        assertThat(call(null, HttpMethod.DELETE, "/me", null).getResponse().getStatus()).isEqualTo(401);
    }

    @Test
    void trendingHashtagsArePublicForGuests() throws Exception {
        MvcResult result = call(null, HttpMethod.GET, "/hashtags/trending", null);

        assertThat(result.getResponse().getStatus()).isEqualTo(200);
        assertThat(body(result)).startsWith("[");
    }

    @Test
    void noteOverSixtyCharactersIsRejected() throws Exception {
        String user = "note" + run;
        call(user, HttpMethod.POST, "/me/sync",
                "{\"username\":\"%s\",\"displayName\":\"%s\",\"dateOfBirth\":\"1998-04-12\",\"termsAccepted\":true}"
                        .formatted(user, user));
        try {
            MvcResult tooLong = call(user, HttpMethod.PUT, "/me/note", "{\"text\":\"" + "a".repeat(61) + "\"}");
            assertThat(tooLong.getResponse().getStatus()).isEqualTo(400);
            assertThat((String) JsonPath.read(body(tooLong), "$.code")).isEqualTo("VALIDATION_FAILED");

            MvcResult exact = call(user, HttpMethod.PUT, "/me/note", "{\"text\":\"" + "a".repeat(60) + "\"}");
            assertThat(exact.getResponse().getStatus()).isEqualTo(200);
        } finally {
            call(user, HttpMethod.DELETE, "/me", null);
        }
    }

    @Test
    void profileByUuidMatchesProfileByUsername() throws Exception {
        String user = "byid" + run;
        String id = signUp(user);
        try {
            MvcResult byName = call(null, HttpMethod.GET, "/users/" + user, null);
            MvcResult byId = call(null, HttpMethod.GET, "/users/" + id, null);

            assertThat(byName.getResponse().getStatus()).isEqualTo(200);
            assertThat(byId.getResponse().getStatus()).isEqualTo(200);
            assertThat(body(byId)).isEqualTo(body(byName));
            assertThat(call(null, HttpMethod.GET, "/users/" + UUID.randomUUID(), null).getResponse().getStatus())
                    .isEqualTo(404);
        } finally {
            call(user, HttpMethod.DELETE, "/me", null);
        }
    }

    @Test
    void blockedUserGetsTheSameAnswerByUuidAndByUsername() throws Exception {
        String target = "blocked" + run;
        String viewer = "viewer" + run;
        String targetId = signUp(target);
        String viewerId = signUp(viewer);
        try {
            assertThat(call(target, HttpMethod.PUT, "/users/" + viewerId + "/block", null).getResponse().getStatus())
                    .isEqualTo(204);

            MvcResult byName = call(viewer, HttpMethod.GET, "/users/" + target, null);
            MvcResult byId = call(viewer, HttpMethod.GET, "/users/" + targetId, null);

            assertThat(byName.getResponse().getStatus()).isEqualTo(404);
            assertThat(byId.getResponse().getStatus()).isEqualTo(404);
            assertThat(body(byId)).isEqualTo(body(byName));
        } finally {
            call(target, HttpMethod.DELETE, "/me", null);
            call(viewer, HttpMethod.DELETE, "/me", null);
        }
    }

    private String signUp(String user) throws Exception {
        MvcResult result = call(user, HttpMethod.POST, "/me/sync",
                "{\"username\":\"%s\",\"displayName\":\"%s\",\"dateOfBirth\":\"1998-04-12\",\"termsAccepted\":true}"
                        .formatted(user, user));
        assertThat(result.getResponse().getStatus()).isEqualTo(200);
        return JsonPath.read(body(result), "$.id");
    }

    private MvcResult availability(String username) throws Exception {
        return call(null, HttpMethod.GET, "/usernames/" + username + "/availability", null);
    }

    private MvcResult call(String user, HttpMethod method, String path, String json) throws Exception {
        MockHttpServletRequestBuilder builder = request(method, API + path).with(req -> {
            int n = NEXT_IP.getAndIncrement();
            req.setRemoteAddr("10.2." + (n / 256 % 256) + "." + (n % 256));
            return req;
        });
        if (user != null) {
            builder.header(HttpHeaders.AUTHORIZATION, "Bearer dev:" + user);
        }
        if (json != null) {
            builder.contentType(MediaType.APPLICATION_JSON).content(json);
        }
        return mockMvc.perform(builder).andReturn();
    }

    private static String body(MvcResult result) throws Exception {
        return result.getResponse().getContentAsString(StandardCharsets.UTF_8);
    }
}
