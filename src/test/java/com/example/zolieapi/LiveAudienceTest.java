package com.example.zolieapi;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;

import com.example.zolieapi.model.enums.Visibility;
import com.example.zolieapi.service.LiveAudienceService;
import com.jayway.jsonpath.JsonPath;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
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
class LiveAudienceTest {

    private static final String API = "/api/v1";
    private static final String ADULT_BIRTHDAY = "1998-04-12";

    private final String run = UUID.randomUUID().toString().substring(0, 8);
    private final List<String> createdUsers = new ArrayList<>();

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private LiveAudienceService liveAudienceService;

    @AfterAll
    void deleteTestUsers() throws Exception {
        for (String user : createdUsers) {
            call(user, HttpMethod.DELETE, "/me", null);
        }
    }

    @Test
    void followersGetPublicPostButPendingAndBlockedDoNot() throws Exception {
        String author = name("pa");
        String follower = name("pb");
        String pending = name("pc");
        String blocked = name("pd");
        String authorId = signUp(author);
        String followerId = signUp(follower);
        signUp(pending);
        String blockedId = signUp(blocked);
        call(follower, HttpMethod.PUT, "/users/" + authorId + "/follow", null);
        call(blocked, HttpMethod.PUT, "/users/" + authorId + "/follow", null);
        call(author, HttpMethod.PUT, "/users/" + blockedId + "/block", null);
        String privateAuthor = name("pe");
        String privateAuthorId = signUp(privateAuthor);
        call(privateAuthor, HttpMethod.PATCH, "/me/settings", "{\"isPrivate\":true}");
        call(pending, HttpMethod.PUT, "/users/" + privateAuthorId + "/follow", null);

        assertThat(liveAudienceService.postAudience(uuid(authorId), Visibility.PUBLIC))
                .containsExactly(uuid(followerId));
        assertThat(liveAudienceService.postAudience(uuid(privateAuthorId), Visibility.PUBLIC)).isEmpty();
    }

    @Test
    void closeFriendsPostGoesOnlyToCloseFriends() throws Exception {
        String author = name("ca");
        String friend = name("cb");
        String follower = name("cc");
        String authorId = signUp(author);
        String friendId = signUp(friend);
        String followerId = signUp(follower);
        call(author, HttpMethod.PUT, "/me/close-friends/" + friendId, null);
        call(follower, HttpMethod.PUT, "/users/" + authorId + "/follow", null);

        assertThat(liveAudienceService.postAudience(uuid(authorId), Visibility.CLOSE_FRIENDS))
                .containsExactly(uuid(friendId))
                .doesNotContain(uuid(followerId));
    }

    @Test
    void privatePostGoesToNobody() throws Exception {
        String author = name("va");
        String follower = name("vb");
        String authorId = signUp(author);
        String followerId = signUp(follower);
        call(follower, HttpMethod.PUT, "/users/" + authorId + "/follow", null);
        call(author, HttpMethod.PUT, "/me/close-friends/" + followerId, null);

        assertThat(liveAudienceService.postAudience(uuid(authorId), Visibility.PRIVATE)).isEmpty();
    }

    private UUID uuid(String id) {
        return UUID.fromString(id);
    }

    private String name(String prefix) {
        return "t" + prefix + run;
    }

    private String signUp(String user) throws Exception {
        String body = "{\"username\":\"%s\",\"displayName\":\"%s\",\"dateOfBirth\":\"%s\",\"termsAccepted\":true}"
                .formatted(user, user, ADULT_BIRTHDAY);
        MvcResult result = call(user, HttpMethod.POST, "/me/sync", body);
        assertThat(result.getResponse().getStatus()).isEqualTo(200);
        createdUsers.add(user);
        return JsonPath.read(body(result), "$.id");
    }

    private MvcResult call(String user, HttpMethod method, String path, String json) throws Exception {
        MockHttpServletRequestBuilder builder = request(method, API + path);
        builder.header(HttpHeaders.AUTHORIZATION, "Bearer dev:" + user);
        if (json != null) {
            builder.contentType(MediaType.APPLICATION_JSON).content(json);
        }
        return mockMvc.perform(builder).andReturn();
    }

    private String body(MvcResult result) throws Exception {
        return result.getResponse().getContentAsString(StandardCharsets.UTF_8);
    }
}
