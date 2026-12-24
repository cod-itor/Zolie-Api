package com.example.zolieapi;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;

import com.example.zolieapi.model.enums.LoginMethod;
import com.example.zolieapi.security.RequestOrigin;
import com.example.zolieapi.service.LoginActivityService;
import com.example.zolieapi.service.MaintenanceService;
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
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

@SpringBootTest(properties = "zolie.auth.dev-tokens-enabled=true")
@AutoConfigureMockMvc
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class SocialRulesTest {

    private static final String API = "/api/v1";
    private static final String BIRTHDAY = "1998-04-12";

    private final String run = UUID.randomUUID().toString().substring(0, 8);
    private final List<String> createdUsers = new ArrayList<>();

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private MaintenanceService maintenanceService;

    @Autowired
    private LoginActivityService loginActivityService;

    @AfterAll
    void deleteTestUsers() throws Exception {
        for (String user : createdUsers) {
            call(user, HttpMethod.DELETE, "/me", null);
        }
    }

    @Test
    void highlightShowsEachStoryOnlyToItsAudienceAndNeverPastBlocksOrPrivacy() throws Exception {
        String owner = name("hla");
        String friend = name("hlb");
        String other = name("hlc");
        String blocked = name("hld");
        String ownerId = signUp(owner);
        String friendId = signUp(friend);
        signUp(other);
        String blockedId = signUp(blocked);
        call(owner, HttpMethod.PUT, "/me/close-friends/" + friendId, null);
        String everyone = read(call(owner, HttpMethod.POST, "/stories", "{\"text\":\"hi all\"}"), "$.id");
        String closeOnly = read(call(owner, HttpMethod.POST, "/stories",
                "{\"text\":\"just friends\",\"audience\":\"close_friends\"}"), "$.id");
        String highlightId = read(call(owner, HttpMethod.POST, "/me/highlights",
                "{\"title\":\"Trip\",\"storyIds\":[\"" + everyone + "\",\"" + closeOnly + "\"]}"), "$.id");
        call(owner, HttpMethod.PUT, "/users/" + blockedId + "/block", null);

        assertThat(JsonPath.<List<Object>>read(body(call(friend, HttpMethod.GET, "/highlights/" + highlightId, null)),
                "$.stories")).hasSize(2);
        assertThat(JsonPath.<List<String>>read(body(call(other, HttpMethod.GET, "/highlights/" + highlightId, null)),
                "$.stories[*].id")).containsExactly(everyone);
        assertThat(JsonPath.<Integer>read(body(call(other, HttpMethod.GET, "/users/" + ownerId + "/highlights", null)),
                "$[0].storyCount")).isEqualTo(1);
        assertThat(status(call(blocked, HttpMethod.GET, "/highlights/" + highlightId, null))).isEqualTo(404);
        assertThat(status(call(blocked, HttpMethod.GET, "/users/" + ownerId + "/highlights", null))).isEqualTo(404);

        call(owner, HttpMethod.PATCH, "/me/settings", "{\"isPrivate\":true}");
        assertThat(status(call(other, HttpMethod.GET, "/highlights/" + highlightId, null))).isEqualTo(404);
        assertThat(status(call(friend, HttpMethod.GET, "/highlights/" + highlightId, null))).isEqualTo(404);
    }

    @Test
    void expiredStoryStaysInTheOwnersArchiveOnly() throws Exception {
        String owner = name("ara");
        String other = name("arb");
        String ownerId = signUp(owner);
        signUp(other);
        String storyId = read(call(owner, HttpMethod.POST, "/stories", "{\"text\":\"old news\"}"), "$.id");
        jdbc.update("update stories set created_at = now() - interval '2 days', expires_at = now() - interval '1 day' "
                + "where id = ?::uuid", storyId);

        maintenanceService.expireStories();

        assertThat(JsonPath.<List<String>>read(body(call(owner, HttpMethod.GET, "/me/stories/archive", null)),
                "$.items[*].id")).containsExactly(storyId);
        assertThat(status(call(owner, HttpMethod.GET, "/stories/" + storyId, null))).isEqualTo(200);
        assertThat(status(call(other, HttpMethod.GET, "/stories/" + storyId, null))).isEqualTo(404);
        assertThat(JsonPath.<List<Object>>read(body(call(other, HttpMethod.GET, "/users/" + ownerId + "/stories", null)),
                "$")).isEmpty();

        String highlightId = read(call(owner, HttpMethod.POST, "/me/highlights",
                "{\"title\":\"Best\",\"storyIds\":[\"" + storyId + "\"]}"), "$.id");
        assertThat(status(call(other, HttpMethod.GET, "/highlights/" + highlightId, null))).isEqualTo(200);
        assertThat(status(call(other, HttpMethod.POST, "/stories/" + storyId + "/reactions",
                "{\"reaction\":\"🔥\"}"))).isEqualTo(201);
    }

    @Test
    void muteHidesPostsAndStoriesFromMyFeedButNotFromTheProfile() throws Exception {
        String author = name("mua");
        String fan = name("mub");
        String authorId = signUp(author);
        signUp(fan);
        call(fan, HttpMethod.PUT, "/users/" + authorId + "/follow", null);
        String postId = read(call(author, HttpMethod.POST, "/posts", "{\"type\":\"text\",\"caption\":\"news\"}"), "$.id");
        call(author, HttpMethod.POST, "/stories", "{\"text\":\"moment\"}");
        assertThat(feedPostIds(fan)).contains(postId);

        call(fan, HttpMethod.PUT, "/users/" + authorId + "/mute", "{\"posts\":true,\"stories\":true}");

        assertThat(feedPostIds(fan)).doesNotContain(postId);
        assertThat(JsonPath.<List<String>>read(body(call(fan, HttpMethod.GET, "/stories/feed", null)), "$[*].user.id"))
                .doesNotContain(authorId);
        assertThat(JsonPath.<List<String>>read(body(call(fan, HttpMethod.GET, "/users/" + authorId + "/posts", null)),
                "$.items[*].id")).contains(postId);
        assertThat(JsonPath.<List<String>>read(body(call(fan, HttpMethod.GET, "/me/muted", null)), "$.items[*].user.id"))
                .containsExactly(authorId);
    }

    @Test
    void restrictedCommentIsHeldUntilTheOwnerApprovesIt() throws Exception {
        String owner = name("rsa");
        String troll = name("rsb");
        String other = name("rsc");
        signUp(owner);
        String trollId = signUp(troll);
        signUp(other);
        String postId = read(call(owner, HttpMethod.POST, "/posts", "{\"type\":\"text\",\"caption\":\"x\"}"), "$.id");
        assertThat(status(call(owner, HttpMethod.PUT, "/users/" + trollId + "/restrict", null))).isEqualTo(204);

        String commentId = read(call(troll, HttpMethod.POST, "/posts/" + postId + "/comments", "{\"text\":\"hey\"}"),
                "$.id");

        assertThat(commentIds(troll, postId)).containsExactly(commentId);
        assertThat(commentIds(other, postId)).isEmpty();
        assertThat(JsonPath.<String>read(body(call(owner, HttpMethod.GET, "/posts/" + postId + "/comments", null)),
                "$.items[0].reviewStatus")).isEqualTo("pending_approval");
        assertThat(JsonPath.<Integer>read(body(call(other, HttpMethod.GET, "/posts/" + postId, null)), "$.commentCount"))
                .isZero();

        assertThat(status(call(other, HttpMethod.POST, "/comments/" + commentId + "/approve", null))).isEqualTo(403);
        assertThat(status(call(owner, HttpMethod.POST, "/comments/" + commentId + "/approve", null))).isEqualTo(200);
        assertThat(commentIds(other, postId)).containsExactly(commentId);
        assertThat(JsonPath.<Integer>read(body(call(other, HttpMethod.GET, "/posts/" + postId, null)), "$.commentCount"))
                .isEqualTo(1);
    }

    @Test
    void hiddenWordsHideACommentFromEveryoneButItsAuthor() throws Exception {
        String owner = name("hwa");
        String author = name("hwb");
        String other = name("hwc");
        signUp(owner);
        signUp(author);
        signUp(other);
        call(owner, HttpMethod.PUT, "/me/hidden-words", "{\"words\":[\"Spam\"]}");
        String postId = read(call(owner, HttpMethod.POST, "/posts", "{\"type\":\"text\",\"caption\":\"x\"}"), "$.id");

        String hiddenId = read(call(author, HttpMethod.POST, "/posts/" + postId + "/comments",
                "{\"text\":\"buy SPAM now\"}"), "$.id");
        String fineId = read(call(author, HttpMethod.POST, "/posts/" + postId + "/comments",
                "{\"text\":\"spammy is a different word\"}"), "$.id");

        assertThat(commentIds(author, postId)).containsExactlyInAnyOrder(hiddenId, fineId);
        assertThat(commentIds(other, postId)).containsExactly(fineId);
        assertThat(commentIds(owner, postId)).containsExactly(fineId);
        assertThat(JsonPath.<List<String>>read(body(call(owner, HttpMethod.GET, "/posts/" + postId + "/comments/hidden",
                null)), "$.items[*].id")).containsExactly(hiddenId);
        assertThat(status(call(other, HttpMethod.GET, "/posts/" + postId + "/comments/hidden", null))).isEqualTo(403);
    }

    @Test
    void onlyTheOwnerPinsOneTopLevelCommentAndItComesFirst() throws Exception {
        String owner = name("pna");
        String fan = name("pnb");
        signUp(owner);
        signUp(fan);
        String postId = read(call(owner, HttpMethod.POST, "/posts", "{\"type\":\"text\",\"caption\":\"x\"}"), "$.id");
        String first = read(call(fan, HttpMethod.POST, "/posts/" + postId + "/comments", "{\"text\":\"first\"}"), "$.id");
        String reply = read(call(fan, HttpMethod.POST, "/posts/" + postId + "/comments",
                "{\"text\":\"reply\",\"parentId\":\"" + first + "\"}"), "$.id");
        String second = read(call(fan, HttpMethod.POST, "/posts/" + postId + "/comments", "{\"text\":\"second\"}"), "$.id");

        assertThat(status(call(fan, HttpMethod.PUT, "/posts/" + postId + "/pinned-comment",
                "{\"commentId\":\"" + first + "\"}"))).isEqualTo(403);
        assertThat(status(call(owner, HttpMethod.PUT, "/posts/" + postId + "/pinned-comment",
                "{\"commentId\":\"" + reply + "\"}"))).isEqualTo(422);
        assertThat(status(call(owner, HttpMethod.PUT, "/posts/" + postId + "/pinned-comment",
                "{\"commentId\":\"" + first + "\"}"))).isEqualTo(200);

        assertThat(commentIds(fan, postId)).containsExactly(first, second);
        assertThat(JsonPath.<List<String>>read(body(call(fan, HttpMethod.GET,
                "/posts/" + postId + "/comments?sort=top", null)), "$.items[*].id")).containsExactly(first, second);
        MvcResult edited = call(fan, HttpMethod.PATCH, "/comments/" + second, "{\"text\":\"second, edited\"}");
        assertThat(JsonPath.<Boolean>read(body(edited), "$.edited")).isTrue();
        assertThat(status(call(owner, HttpMethod.PATCH, "/comments/" + second, "{\"text\":\"nope\"}"))).isEqualTo(403);
    }

    @Test
    void likesOnOnePostAreGroupedButTheUngroupedListIsUnchanged() throws Exception {
        String owner = name("gra");
        String first = name("grb");
        String second = name("grc");
        signUp(owner);
        signUp(first);
        signUp(second);
        String postId = read(call(owner, HttpMethod.POST, "/posts", "{\"type\":\"text\",\"caption\":\"x\"}"), "$.id");
        call(first, HttpMethod.PUT, "/posts/" + postId + "/like", "{\"reaction\":\"🔥\"}");
        call(second, HttpMethod.PUT, "/posts/" + postId + "/like", null);

        String grouped = body(call(owner, HttpMethod.GET, "/notifications?grouped=true", null));
        String plain = body(call(owner, HttpMethod.GET, "/notifications", null));

        assertThat(JsonPath.<List<Object>>read(grouped, "$.items")).hasSize(1);
        assertThat(JsonPath.<Integer>read(grouped, "$.items[0].actorCount")).isEqualTo(2);
        assertThat(JsonPath.<List<Object>>read(grouped, "$.items[0].actors")).hasSize(2);
        assertThat(JsonPath.<List<Object>>read(plain, "$.items")).hasSize(2);
        assertThat(JsonPath.<List<String>>read(plain, "$.items[0].*")).hasSize(10);
        assertThat(JsonPath.<List<String>>read(body(call(owner, HttpMethod.GET,
                "/posts/" + postId + "/reactions?reaction=🔥", null)), "$.items[*].reaction")).containsExactly("🔥");
    }

    @Test
    void storyStickersAreValidatedAndQuizShowsTheResultAfterVoting() throws Exception {
        String owner = name("ska");
        String fan = name("skb");
        String shy = name("skc");
        signUp(owner);
        signUp(fan);
        String shyId = signUp(shy);
        call(shy, HttpMethod.PATCH, "/me/settings", "{\"whoCanMention\":\"nobody\"}");

        assertThat(status(call(owner, HttpMethod.POST, "/stories",
                "{\"text\":\"x\",\"stickers\":[{\"type\":\"poll\",\"options\":[\"only one\"]}]}"))).isEqualTo(422);
        assertThat(status(call(owner, HttpMethod.POST, "/stories",
                "{\"text\":\"x\",\"stickers\":[{\"type\":\"link\",\"url\":\"javascript:alert(1)\"}]}"))).isEqualTo(422);
        assertThat(status(call(owner, HttpMethod.POST, "/stories",
                "{\"text\":\"x\",\"stickers\":[{\"type\":\"mention\",\"userId\":\"" + shyId + "\"}]}"))).isEqualTo(403);

        MvcResult story = call(owner, HttpMethod.POST, "/stories", "{\"text\":\"quiz time\",\"stickers\":["
                + "{\"type\":\"quiz\",\"prompt\":\"Capital?\",\"options\":[\"Phnom Penh\",\"Kampot\"],\"correctOption\":0},"
                + "{\"type\":\"link\",\"url\":\"https://zolie.app\"}]}");
        assertThat(status(story)).isEqualTo(201);
        String storyId = read(story, "$.id");
        String stickerId = JsonPath.<List<String>>read(body(story), "$.stickers[?(@.type == 'quiz')].id").get(0);

        String before = body(call(fan, HttpMethod.GET, "/stories/" + storyId, null));
        assertThat(JsonPath.<List<Object>>read(before, "$.stickers[?(@.type == 'quiz')].correctOption")).containsOnlyNulls();
        assertThat(JsonPath.<List<Object>>read(before, "$.stickers[?(@.type == 'quiz')].options[0].voteCount"))
                .containsOnlyNulls();

        MvcResult vote = call(fan, HttpMethod.POST, "/stories/" + storyId + "/stickers/" + stickerId + "/votes",
                "{\"option\":1}");
        assertThat(JsonPath.<Boolean>read(body(vote), "$.isCorrect")).isFalse();
        assertThat(JsonPath.<Integer>read(body(vote), "$.correctOption")).isZero();
        assertThat(JsonPath.<Integer>read(body(vote), "$.options[1].voteCount")).isEqualTo(1);
        assertThat(status(call(fan, HttpMethod.POST, "/stories/" + storyId + "/stickers/" + stickerId + "/votes",
                "{\"option\":0}"))).isEqualTo(409);
    }

    @Test
    void profileShowsMyMuteAndRestrictOnlyToMe() throws Exception {
        String me = name("pma");
        String them = name("pmb");
        signUp(me);
        String themId = signUp(them);

        String before = body(call(me, HttpMethod.GET, "/users/" + them, null));
        assertThat(JsonPath.<Boolean>read(before, "$.isMutedByMe")).isFalse();
        assertThat(JsonPath.<Boolean>read(before, "$.isRestrictedByMe")).isFalse();
        assertThat(JsonPath.<Object>read(before, "$.mute")).isNull();

        call(me, HttpMethod.PUT, "/users/" + themId + "/mute", "{\"stories\":true}");
        call(me, HttpMethod.PUT, "/users/" + themId + "/restrict", null);
        String after = body(call(me, HttpMethod.GET, "/users/" + them, null));
        assertThat(JsonPath.<Boolean>read(after, "$.isMutedByMe")).isTrue();
        assertThat(JsonPath.<Boolean>read(after, "$.mute.stories")).isTrue();
        assertThat(JsonPath.<Boolean>read(after, "$.mute.posts")).isFalse();
        assertThat(JsonPath.<Boolean>read(after, "$.isRestrictedByMe")).isTrue();

        String theirView = body(call(them, HttpMethod.GET, "/users/" + me, null));
        assertThat(JsonPath.<Boolean>read(theirView, "$.isMutedByMe")).isFalse();
        assertThat(JsonPath.<Boolean>read(theirView, "$.isRestrictedByMe")).isFalse();
        assertThat(JsonPath.<Object>read(body(call(me, HttpMethod.GET, "/users/" + me, null)), "$.isMutedByMe")).isNull();
        assertThat(JsonPath.<Object>read(body(call(null, HttpMethod.GET, "/users/" + them, null)), "$.isRestrictedByMe"))
                .isNull();
    }

    @Test
    void loginActivityMarksOnlyTheSignInOfThisDevice() throws Exception {
        String user = name("lga");
        signUp(user);
        String chrome = "Mozilla/5.0 (Macintosh; Intel Mac OS X 14_0) AppleWebKit/537.36 Chrome/131.0 Safari/537.36";
        String firefox = "Mozilla/5.0 (Windows NT 10.0; rv:133.0) Gecko/20100101 Firefox/133.0";
        loginActivityService.recordLogin("dev-" + user, LoginMethod.PASSWORD, new RequestOrigin("127.0.0.1", chrome));
        loginActivityService.recordLogin("dev-" + user, LoginMethod.PASSWORD, new RequestOrigin("127.0.0.1", firefox));

        String fromChrome = body(mockMvc.perform(request(HttpMethod.GET, API + "/me/login-activity")
                .header(HttpHeaders.AUTHORIZATION, "Bearer dev:" + user)
                .header(HttpHeaders.USER_AGENT, chrome)).andReturn());
        assertThat(JsonPath.<List<String>>read(fromChrome, "$.items[?(@.current == true)].deviceName"))
                .containsExactly("Chrome on Mac");

        String fromSafari = body(mockMvc.perform(request(HttpMethod.GET, API + "/me/login-activity")
                .header(HttpHeaders.AUTHORIZATION, "Bearer dev:" + user)
                .header(HttpHeaders.USER_AGENT, "Mozilla/5.0 (iPhone) Safari/604.1")).andReturn());
        assertThat(JsonPath.<List<Object>>read(fromSafari, "$.items[?(@.current == true)]")).isEmpty();
    }

    private List<String> feedPostIds(String user) throws Exception {
        return JsonPath.read(body(call(user, HttpMethod.GET, "/feed/home", null)), "$.items[*].id");
    }

    private List<String> commentIds(String user, String postId) throws Exception {
        return JsonPath.read(body(call(user, HttpMethod.GET, "/posts/" + postId + "/comments", null)), "$.items[*].id");
    }

    private String name(String prefix) {
        return "t" + prefix + run;
    }

    private String signUp(String user) throws Exception {
        MvcResult result = call(user, HttpMethod.POST, "/me/sync",
                "{\"username\":\"%s\",\"displayName\":\"%s\",\"dateOfBirth\":\"%s\",\"termsAccepted\":true}"
                        .formatted(user, user, BIRTHDAY));
        assertThat(status(result)).isEqualTo(200);
        createdUsers.add(user);
        return read(result, "$.id");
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

    private int status(MvcResult result) {
        return result.getResponse().getStatus();
    }

    private String body(MvcResult result) throws Exception {
        return result.getResponse().getContentAsString(StandardCharsets.UTF_8);
    }

    private String read(MvcResult result, String path) throws Exception {
        return JsonPath.read(body(result), path);
    }
}
