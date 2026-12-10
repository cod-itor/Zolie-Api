package com.example.zolieapi;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;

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
class SafetyRulesTest {

    private static final String API = "/api/v1";
    private static final String ADULT_BIRTHDAY = "1998-04-12";
    private static final String TEEN_BIRTHDAY = "2011-04-12";

    private final String run = UUID.randomUUID().toString().substring(0, 8);
    private final List<String> createdUsers = new ArrayList<>();

    @Autowired
    private MockMvc mockMvc;

    @AfterAll
    void deleteTestUsers() throws Exception {
        for (String user : createdUsers) {
            call(user, HttpMethod.DELETE, "/me", null);
        }
    }

    @Test
    void signUpUnderThirteenIsRefused() throws Exception {
        String child = name("child");
        MvcResult result = call(child, HttpMethod.POST, "/me/sync", signUpBody(child, "2018-01-01"));

        assertThat(result.getResponse().getStatus()).isEqualTo(422);
        assertThat(code(result)).isEqualTo("UNDER_13");
    }

    @Test
    void teenIsPrivateByDefaultAndLockedOutOfDating() throws Exception {
        String teen = name("teen");
        MvcResult signUp = signUp(teen, TEEN_BIRTHDAY);

        assertThat(read(signUp, "$.accountType")).isEqualTo("private");
        assertThat(read(signUp, "$.ageGroup")).isEqualTo("teen");
        assertThat(read(call(teen, HttpMethod.GET, "/dating/eligibility", null), "$.reason")).isEqualTo("under_18");

        MvcResult profile = call(teen, HttpMethod.PUT, "/dating/profile", "{\"gender\":\"man\"}");
        assertThat(profile.getResponse().getStatus()).isEqualTo(403);
        assertThat(code(profile)).isEqualTo("UNDER_18");
    }

    @Test
    void dateOfBirthCannotBeChanged() throws Exception {
        String user = name("dob");
        signUp(user, ADULT_BIRTHDAY);

        MvcResult result = call(user, HttpMethod.PATCH, "/me", "{\"dateOfBirth\":\"1990-01-01\"}");

        assertThat(result.getResponse().getStatus()).isEqualTo(422);
    }

    @Test
    void guestCanReadPublicContentButCannotWrite() throws Exception {
        String author = name("pub");
        signUp(author, ADULT_BIRTHDAY);
        String postId = read(call(author, HttpMethod.POST, "/posts", "{\"type\":\"text\",\"caption\":\"hello\"}"), "$.id");

        assertThat(call(null, HttpMethod.GET, "/posts/" + postId, null).getResponse().getStatus()).isEqualTo(200);
        assertThat(call(null, HttpMethod.GET, "/feed/public", null).getResponse().getStatus()).isEqualTo(200);

        MvcResult like = call(null, HttpMethod.PUT, "/posts/" + postId + "/like", null);
        assertThat(like.getResponse().getStatus()).isEqualTo(401);
        assertThat(code(like)).isEqualTo("AUTH_REQUIRED");
    }

    @Test
    void privateAccountHidesPostsUntilTheFollowIsApproved() throws Exception {
        String owner = name("priv");
        String fan = name("fan");
        String ownerId = read(signUp(owner, ADULT_BIRTHDAY), "$.id");
        String fanId = read(signUp(fan, ADULT_BIRTHDAY), "$.id");
        call(owner, HttpMethod.PATCH, "/me/settings", "{\"isPrivate\":true}");
        String postId = read(call(owner, HttpMethod.POST, "/posts", "{\"type\":\"text\",\"caption\":\"private\"}"), "$.id");

        assertThat(call(fan, HttpMethod.GET, "/posts/" + postId, null).getResponse().getStatus()).isEqualTo(404);
        assertThat(read(call(fan, HttpMethod.PUT, "/users/" + ownerId + "/follow", null), "$.followStatus"))
                .isEqualTo("requested");
        assertThat(call(fan, HttpMethod.GET, "/posts/" + postId, null).getResponse().getStatus()).isEqualTo(404);

        call(owner, HttpMethod.POST, "/me/follow-requests/" + fanId + "/accept", null);
        assertThat(call(fan, HttpMethod.GET, "/posts/" + postId, null).getResponse().getStatus()).isEqualTo(200);
    }

    @Test
    void blockHidesBothPeopleFromEachOther() throws Exception {
        String first = name("blka");
        String second = name("blkb");
        signUp(first, ADULT_BIRTHDAY);
        String secondId = read(signUp(second, ADULT_BIRTHDAY), "$.id");
        String postId = read(call(second, HttpMethod.POST, "/posts", "{\"type\":\"text\",\"caption\":\"x\"}"), "$.id");

        call(first, HttpMethod.PUT, "/users/" + secondId + "/block", null);

        assertThat(call(second, HttpMethod.GET, "/users/" + first, null).getResponse().getStatus()).isEqualTo(404);
        assertThat(call(first, HttpMethod.GET, "/posts/" + postId, null).getResponse().getStatus()).isEqualTo(404);
        assertThat(call(second, HttpMethod.POST, "/conversations", "{\"userId\":\"" + idOf(first) + "\"}")
                .getResponse().getStatus()).isEqualTo(404);
    }

    @Test
    void likingTwiceCountsOnce() throws Exception {
        String author = name("lka");
        String fan = name("lkb");
        signUp(author, ADULT_BIRTHDAY);
        signUp(fan, ADULT_BIRTHDAY);
        String postId = read(call(author, HttpMethod.POST, "/posts", "{\"type\":\"text\",\"caption\":\"x\"}"), "$.id");

        call(fan, HttpMethod.PUT, "/posts/" + postId + "/like", null);
        MvcResult second = call(fan, HttpMethod.PUT, "/posts/" + postId + "/like", null);

        assertThat(JsonPath.<Integer>read(body(second), "$.likeCount")).isEqualTo(1);
    }

    @Test
    void closeFriendsPostIsVisibleOnlyToTheList() throws Exception {
        String author = name("cfa");
        String friend = name("cfb");
        String other = name("cfc");
        signUp(author, ADULT_BIRTHDAY);
        String friendId = read(signUp(friend, ADULT_BIRTHDAY), "$.id");
        signUp(other, ADULT_BIRTHDAY);
        call(author, HttpMethod.PUT, "/me/close-friends/" + friendId, null);
        String postId = read(call(author, HttpMethod.POST, "/posts",
                "{\"type\":\"text\",\"caption\":\"x\",\"visibility\":\"close_friends\"}"), "$.id");

        assertThat(call(friend, HttpMethod.GET, "/posts/" + postId, null).getResponse().getStatus()).isEqualTo(200);
        assertThat(call(other, HttpMethod.GET, "/posts/" + postId, null).getResponse().getStatus()).isEqualTo(404);
    }

    @Test
    void onlyOneIntroPerPersonAndMutualLikeMakesOneMatch() throws Exception {
        String first = name("dta");
        String second = name("dtb");
        String firstId = read(signUp(first, ADULT_BIRTHDAY), "$.id");
        String secondId = read(signUp(second, ADULT_BIRTHDAY), "$.id");
        for (String user : List.of(first, second)) {
            call(user, HttpMethod.PUT, "/dating/profile", "{\"gender\":\"" + (user.equals(first) ? "man" : "woman") + "\"}");
            call(user, HttpMethod.PUT, "/dating/location", "{\"lat\":-33.5,\"lng\":-70.5}");
        }

        MvcResult intro = call(first, HttpMethod.POST, "/dating/intros",
                "{\"toUserId\":\"" + secondId + "\",\"message\":\"hi\"}");
        MvcResult again = call(first, HttpMethod.POST, "/dating/intros",
                "{\"toUserId\":\"" + secondId + "\",\"message\":\"hi again\"}");
        MvcResult likeBack = call(second, HttpMethod.POST, "/dating/likes", "{\"toUserId\":\"" + firstId + "\"}");

        assertThat(intro.getResponse().getStatus()).isEqualTo(200);
        assertThat(again.getResponse().getStatus()).isEqualTo(409);
        assertThat(code(again)).isEqualTo("INTRO_ALREADY_SENT");
        assertThat(JsonPath.<Boolean>read(body(likeBack), "$.matched")).isTrue();
        assertThat(JsonPath.<List<Object>>read(body(call(first, HttpMethod.GET, "/dating/matches", null)), "$.items"))
                .hasSize(1);
    }

    @Test
    void onlyMembersCanUseAGroupChat() throws Exception {
        String owner = name("gra");
        String member = name("grb");
        String outsider = name("grc");
        signUp(owner, ADULT_BIRTHDAY);
        String memberId = read(signUp(member, ADULT_BIRTHDAY), "$.id");
        signUp(outsider, ADULT_BIRTHDAY);
        String groupId = read(call(owner, HttpMethod.POST, "/conversations/groups",
                "{\"title\":\"Trip\",\"memberIds\":[\"" + memberId + "\"]}"), "$.id");

        assertThat(call(member, HttpMethod.POST, "/conversations/" + groupId + "/messages", "{\"text\":\"hi\"}")
                .getResponse().getStatus()).isEqualTo(201);
        assertThat(call(outsider, HttpMethod.GET, "/conversations/" + groupId + "/messages", null)
                .getResponse().getStatus()).isEqualTo(404);
        assertThat(call(outsider, HttpMethod.POST, "/conversations/" + groupId + "/messages", "{\"text\":\"hi\"}")
                .getResponse().getStatus()).isEqualTo(404);
        assertThat(call(member, HttpMethod.PATCH, "/conversations/" + groupId, "{\"title\":\"Mine\"}")
                .getResponse().getStatus()).isEqualTo(403);
    }

    private String name(String prefix) {
        return "t" + prefix + run;
    }

    private MvcResult signUp(String user, String dateOfBirth) throws Exception {
        MvcResult result = call(user, HttpMethod.POST, "/me/sync", signUpBody(user, dateOfBirth));
        assertThat(result.getResponse().getStatus()).isEqualTo(200);
        createdUsers.add(user);
        return result;
    }

    private String signUpBody(String user, String dateOfBirth) {
        return "{\"username\":\"%s\",\"displayName\":\"%s\",\"dateOfBirth\":\"%s\",\"termsAccepted\":true}"
                .formatted(user, user, dateOfBirth);
    }

    private String idOf(String user) throws Exception {
        return read(call(user, HttpMethod.GET, "/me", null), "$.id");
    }

    private MvcResult call(String user, HttpMethod method, String path, String json) throws Exception {
        MockHttpServletRequestBuilder builder = request(method, API + path);
        if (user != null) {
            builder.header(HttpHeaders.AUTHORIZATION, "Bearer dev:" + user);
        }
        if (json != null) {
            builder.contentType(MediaType.APPLICATION_JSON).content(json);
        }
        return mockMvc.perform(builder).andReturn();
    }

    private String body(MvcResult result) throws Exception {
        return result.getResponse().getContentAsString(StandardCharsets.UTF_8);
    }

    private String read(MvcResult result, String path) throws Exception {
        return JsonPath.read(body(result), path);
    }

    private String code(MvcResult result) throws Exception {
        return read(result, "$.code");
    }
}
