package com.example.zolieapi;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;

import com.jayway.jsonpath.JsonPath;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;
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

/**
 * The three things the redesigned Home feed adds to a post: the people you follow who reacted, the top comment and the
 * story ring of the author.
 */
@SpringBootTest(properties = {"zolie.auth.dev-tokens-enabled=true",
        "spring.jpa.properties.hibernate.generate_statistics=true"})
@AutoConfigureMockMvc
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class FeedSocialPreviewTest {

    private static final String API = "/api/v1";
    private static final String BIRTHDAY = "1998-04-12";

    private final String run = UUID.randomUUID().toString().substring(0, 8);
    private final List<String> createdUsers = new ArrayList<>();

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private jakarta.persistence.EntityManagerFactory entityManagerFactory;

    @AfterAll
    void deleteTestUsers() throws Exception {
        for (String user : createdUsers) {
            call(user, HttpMethod.DELETE, "/me", null);
        }
    }

    // ---------------------------------------------------------------- friendsWhoReacted

    @Test
    void friendsWhoReactedAreFollowedActivePeopleNewestFirstAtMostTwo() throws Exception {
        String viewer = name("fv");
        String author = name("fa");
        String f1 = name("f1");
        String f2 = name("f2");
        String f3 = name("f3");
        String stranger = name("fs");
        String blockedByViewer = name("fb");
        String blockedViewer = name("fc");
        String deactivated = name("fd");
        String privateFriend = name("fp");
        String viewerId = signUp(viewer);
        String authorId = signUp(author);
        String f1Id = signUp(f1);
        String f2Id = signUp(f2);
        String f3Id = signUp(f3);
        signUp(stranger);
        String blockedByViewerId = signUp(blockedByViewer);
        String blockedViewerId = signUp(blockedViewer);
        String deactivatedId = signUp(deactivated);
        String privateId = signUp(privateFriend);
        jdbc.update("update users set account_type = 'private' where id = ?::uuid", privateId);
        for (String followed : List.of(authorId, f1Id, f2Id, f3Id, deactivatedId, privateId)) {
            call(viewer, HttpMethod.PUT, "/users/" + followed + "/follow", null);
        }
        // blocks remove follows, so the follow rows are put back to prove the query itself skips blocked people
        call(viewer, HttpMethod.PUT, "/users/" + blockedByViewerId + "/block", null);
        call(blockedViewer, HttpMethod.PUT, "/users/" + viewerId + "/block", null);
        follow(viewerId, blockedByViewerId, "accepted");
        follow(viewerId, blockedViewerId, "accepted");
        jdbc.update("update users set status = 'deactivated' where id = ?::uuid", deactivatedId);
        assertThat(jdbc.queryForObject("select status from follows where follower_id = ?::uuid and followed_id = ?::uuid",
                String.class, viewerId, privateId)).isEqualTo("pending");

        String postId = read(call(author, HttpMethod.POST, "/posts", "{\"type\":\"text\",\"caption\":\"hi\"}"), "$.id");
        for (String user : List.of(f1, f2, f3, stranger, blockedByViewer, blockedViewer, privateFriend, viewer, author)) {
            if (!user.equals(deactivated)) {
                call(user, HttpMethod.PUT, "/posts/" + postId + "/like", null);
            }
        }
        jdbc.update("insert into post_likes (post_id, user_id, created_at, reaction) values (?::uuid, ?::uuid, now() - interval '30 minutes', '💜')",
                postId, deactivatedId);
        react(postId, f1Id, 300);
        react(postId, f2Id, 200);
        react(postId, f3Id, 100);
        for (String newest : List.of(blockedByViewerId, blockedViewerId, privateId, deactivatedId)) {
            react(postId, newest, 10);
        }

        assertThat(friends(viewer, postId)).containsExactly(f3, f2);

        call(f3, HttpMethod.DELETE, "/posts/" + postId + "/like", null);
        assertThat(friends(viewer, postId)).containsExactly(f2, f1);

        call(f2, HttpMethod.DELETE, "/posts/" + postId + "/like", null);
        call(f1, HttpMethod.DELETE, "/posts/" + postId + "/like", null);
        assertThat(friends(viewer, postId)).isEmpty();
        assertThat(friends(stranger, postId)).as("someone who follows nobody").isEmpty();
        assertThat((List<?>) JsonPath.read(body(call(null, HttpMethod.GET, "/posts/" + postId, null)),
                "$.friendsWhoReacted")).as("guests").isEmpty();
    }

    @Test
    void friendsAreAlsoFilledOnTheFollowingFeedAndProfilePosts() throws Exception {
        String viewer = name("gv");
        String author = name("ga");
        String friend = name("gf");
        String viewerId = signUp(viewer);
        String authorId = signUp(author);
        String friendId = signUp(friend);
        call(viewer, HttpMethod.PUT, "/users/" + authorId + "/follow", null);
        call(viewer, HttpMethod.PUT, "/users/" + friendId + "/follow", null);
        String postId = read(call(author, HttpMethod.POST, "/posts", "{\"type\":\"text\",\"caption\":\"feed\"}"), "$.id");
        call(friend, HttpMethod.PUT, "/posts/" + postId + "/like", null);

        for (String path : List.of("/feed/home?tab=following", "/users/" + authorId + "/posts")) {
            String body = body(call(viewer, HttpMethod.GET, path, null));
            assertThat(JsonPath.<List<String>>read(body, "$.items[?(@.id == '" + postId + "')].friendsWhoReacted[*].username"))
                    .as(path).containsExactly(friend);
        }
        assertThat(viewerId).isNotBlank();
    }

    // ---------------------------------------------------------------- topComment

    @Test
    void topCommentIsTheMostLikedVisibleTopLevelCommentTiesToTheNewestAndCutTo200() throws Exception {
        String viewer = name("cv");
        String author = name("ca");
        String c1 = name("c1");
        String c2 = name("c2");
        String c3 = name("c3");
        String c4 = name("c4");
        String c5 = name("c5");
        String viewerId = signUp(viewer);
        String authorId = signUp(author);
        signUp(c1);
        signUp(c2);
        signUp(c3);
        String c4Id = signUp(c4);
        String c5Id = signUp(c5);
        call(c4, HttpMethod.PUT, "/users/" + viewerId + "/block", null);
        String postId = read(call(author, HttpMethod.POST, "/posts", "{\"type\":\"text\",\"caption\":\"p\"}"), "$.id");
        assertThat(top(viewer, postId, "$.topComment")).as("no comments yet").isNull();

        String blockedComment = comment(c4, postId, "blocked and very popular");
        String low = comment(c1, postId, "low");
        String longOne = comment(c2, postId, "x".repeat(300));
        String newest = comment(c3, postId, "newest of the tie");
        String hiddenComment = comment(c5, postId, "hidden but popular");
        likes(blockedComment, 50);
        likes(low, 1);
        likes(longOne, 5);
        likes(newest, 5);
        likes(hiddenComment, 40);
        jdbc.update("update comments set created_at = now() - interval '3 hours' where id = ?::uuid", longOne);
        jdbc.update("update comments set created_at = now() - interval '1 hour' where id = ?::uuid", newest);
        jdbc.update("update comments set hidden_reason = 'hidden_words' where id = ?::uuid", hiddenComment);

        String body = body(call(viewer, HttpMethod.GET, "/posts/" + postId, null));
        assertThat((String) JsonPath.read(body, "$.topComment.id")).as("tie goes to the newest").isEqualTo(newest);
        assertThat((String) JsonPath.read(body, "$.topComment.author.username")).isEqualTo(c3);
        assertThat((Integer) JsonPath.read(body, "$.topComment.likeCount")).isEqualTo(5);
        assertThat((String) JsonPath.read(body, "$.topComment.createdAt")).endsWith("Z");
        assertThat((Object) JsonPath.read(body, "$.topComment.author.hasActiveStory")).isNull();

        call(c3, HttpMethod.DELETE, "/comments/" + newest, null);
        body = body(call(viewer, HttpMethod.GET, "/posts/" + postId, null));
        assertThat((String) JsonPath.read(body, "$.topComment.id")).as("removed comment is skipped").isEqualTo(longOne);
        assertThat((String) JsonPath.read(body, "$.topComment.text")).hasSize(200);

        String reply = read(call(c1, HttpMethod.POST, "/posts/" + postId + "/comments",
                "{\"text\":\"reply\",\"parentId\":\"" + low + "\"}"), "$.id");
        likes(reply, 100);
        assertThat(top(viewer, postId, "$.topComment.id")).as("replies never count").isEqualTo(longOne);

        call(viewer, HttpMethod.PUT, "/users/" + c2Id(c2) + "/block", null);
        assertThat(top(viewer, postId, "$.topComment.id")).as("viewer blocked the commenter").isEqualTo(low);
        call(viewer, HttpMethod.DELETE, "/users/" + c2Id(c2) + "/block", null);

        jdbc.update("update users set status = 'deactivated' where username = ?", c1);
        jdbc.update("update users set status = 'deactivated' where username = ?", c2);
        assertThat(top(viewer, postId, "$.topComment")).as("only deactivated or hidden or blocked left").isNull();
        jdbc.update("update users set status = 'active' where username in (?, ?)", c1, c2);

        jdbc.update("update posts set comments_enabled = false where id = ?::uuid", postId);
        assertThat(top(viewer, postId, "$.topComment")).as("comments are off").isNull();
        assertThat(authorId).isNotBlank();
        assertThat(c4Id + c5Id).isNotBlank();
    }

    @Test
    void topCommentIsAlsoAvailableToGuests() throws Exception {
        String author = name("ta");
        String commenter = name("tc");
        signUp(author);
        signUp(commenter);
        String postId = read(call(author, HttpMethod.POST, "/posts", "{\"type\":\"text\",\"caption\":\"p\"}"), "$.id");
        String id = comment(commenter, postId, "hello guests");

        assertThat((String) JsonPath.read(body(call(null, HttpMethod.GET, "/posts/" + postId, null)),
                "$.topComment.id")).isEqualTo(id);
    }

    // ---------------------------------------------------------------- story flags

    @Test
    void authorsCarryAnActiveAndUnseenStoryFlagOnlyForStoriesTheViewerMaySee() throws Exception {
        String viewer = name("sv");
        String author = name("sa");
        String viewerId = signUp(viewer);
        String authorId = signUp(author);
        call(viewer, HttpMethod.PUT, "/users/" + authorId + "/follow", null);
        String postId = read(call(author, HttpMethod.POST, "/posts", "{\"type\":\"text\",\"caption\":\"p\"}"), "$.id");

        assertThat(flags(viewer, postId)).as("no story").containsExactly(false, false);

        String first = read(call(author, HttpMethod.POST, "/stories", "{\"text\":\"one\"}"), "$.id");
        assertThat(flags(viewer, postId)).as("a fresh story").containsExactly(true, true);

        call(viewer, HttpMethod.POST, "/stories/" + first + "/views", null);
        assertThat(flags(viewer, postId)).as("viewed").containsExactly(true, false);

        String second = read(call(author, HttpMethod.POST, "/stories", "{\"text\":\"two\"}"), "$.id");
        assertThat(flags(viewer, postId)).as("one more not viewed").containsExactly(true, true);

        call(viewer, HttpMethod.POST, "/stories/" + second + "/views", null);
        jdbc.update("update stories set created_at = now() - interval '2 days', expires_at = now() - interval '1 day' where author_id = ?::uuid",
                authorId);
        assertThat(flags(viewer, postId)).as("expired").containsExactly(false, false);

        String third = read(call(author, HttpMethod.POST, "/stories", "{\"text\":\"three\"}"), "$.id");
        assertThat(flags(viewer, postId)).containsExactly(true, true);
        call(viewer, HttpMethod.PUT, "/users/" + authorId + "/mute", "{\"stories\":true}");
        assertThat(flags(viewer, postId)).as("stories muted by the viewer").containsExactly(false, false);
        call(viewer, HttpMethod.DELETE, "/users/" + authorId + "/mute", null);
        assertThat(flags(viewer, postId)).containsExactly(true, true);
        assertThat(third).isNotBlank();
        assertThat(viewerId).isNotBlank();
    }

    @Test
    void closeFriendsStoriesDoNotShowTheRingToOthersAndYourOwnStoriesAreNeverUnseen() throws Exception {
        String viewer = name("kv");
        String author = name("ka");
        String viewerId = signUp(viewer);
        String authorId = signUp(author);
        call(viewer, HttpMethod.PUT, "/users/" + authorId + "/follow", null);
        String postId = read(call(author, HttpMethod.POST, "/posts", "{\"type\":\"text\",\"caption\":\"p\"}"), "$.id");
        call(author, HttpMethod.POST, "/stories", "{\"text\":\"secret\",\"audience\":\"close_friends\"}");

        assertThat(flags(viewer, postId)).as("not a close friend").containsExactly(false, false);
        call(author, HttpMethod.PUT, "/me/close-friends/" + viewerId, null);
        assertThat(flags(viewer, postId)).as("close friend").containsExactly(true, true);

        call(viewer, HttpMethod.POST, "/stories", "{\"text\":\"mine\"}");
        String mine = read(call(viewer, HttpMethod.POST, "/posts", "{\"type\":\"text\",\"caption\":\"mine\"}"), "$.id");
        assertThat(flags(viewer, mine)).as("own story").containsExactly(true, false);
        assertThat(JsonPath.<List<Boolean>>read(body(call(viewer, HttpMethod.GET, "/users/" + viewerId + "/posts", null)),
                "$.items[?(@.id == '" + mine + "')].author.hasActiveStory")).containsExactly(true);
    }

    @Test
    void storyFlagsStayNullOutsideFeedsAndForGuests() throws Exception {
        String viewer = name("nv");
        String author = name("na");
        signUp(viewer);
        String authorId = signUp(author);
        call(viewer, HttpMethod.PUT, "/users/" + authorId + "/follow", null);
        String postId = read(call(author, HttpMethod.POST, "/posts", "{\"type\":\"text\",\"caption\":\"p\"}"), "$.id");
        call(author, HttpMethod.POST, "/stories", "{\"text\":\"s\"}");
        call(viewer, HttpMethod.PUT, "/posts/" + postId + "/save", null);

        assertThat((Object) JsonPath.read(body(call(null, HttpMethod.GET, "/posts/" + postId, null)),
                "$.author.hasActiveStory")).as("guest").isNull();
        assertThat((Object) JsonPath.read(body(call(null, HttpMethod.GET, "/posts/" + postId, null)),
                "$.author.hasUnseenStory")).as("guest").isNull();
        assertThat(JsonPath.<List<Object>>read(body(call(viewer, HttpMethod.GET, "/me/saved", null)),
                "$.items[?(@.id == '" + postId + "')].author.hasActiveStory")).as("saved posts").containsExactly((Object) null);
    }

    // ---------------------------------------------------------------- no N+1

    @Test
    void theNumberOfQueriesDoesNotGrowWithThePageSize() throws Exception {
        String viewer = name("qv");
        String viewerId = signUp(viewer);
        List<String> authors = new ArrayList<>();
        for (int i = 0; i < 6; i++) {
            String author = name("qa" + i);
            String authorId = signUp(author);
            authors.add(author);
            call(viewer, HttpMethod.PUT, "/users/" + authorId + "/follow", null);
            call(author, HttpMethod.POST, "/stories", "{\"text\":\"s\"}");
            for (int p = 0; p < 3; p++) {
                String postId = read(call(author, HttpMethod.POST, "/posts", "{\"type\":\"text\",\"caption\":\"p" + p + "\"}"), "$.id");
                call(viewer, HttpMethod.PUT, "/posts/" + postId + "/like", null);
                comment(authors.get(0), postId, "c" + p);
            }
        }
        call(viewer, HttpMethod.GET, "/feed/home?tab=following&limit=3", null);
        long small = queriesFor(viewer, "/feed/home?tab=following&limit=3");
        long large = queriesFor(viewer, "/feed/home?tab=following&limit=18");
        assertThat((Integer) JsonPath.read(body(call(viewer, HttpMethod.GET, "/feed/home?tab=following&limit=18", null)),
                "$.items.length()")).isEqualTo(18);
        assertThat(small).as("query statistics are switched on").isGreaterThan(5);
        assertThat(large).as("18 posts must use the same number of queries as 3").isEqualTo(small);
        assertThat(viewerId).isNotBlank();
    }

    // ---------------------------------------------------------------- helpers

    private long queriesFor(String user, String path) throws Exception {
        Statistics statistics = entityManagerFactory.unwrap(SessionFactory.class).getStatistics();
        long before = statistics.getPrepareStatementCount();
        assertThat(call(user, HttpMethod.GET, path, null).getResponse().getStatus()).isEqualTo(200);
        return statistics.getPrepareStatementCount() - before;
    }

    private List<String> friends(String viewer, String postId) throws Exception {
        return JsonPath.read(body(call(viewer, HttpMethod.GET, "/posts/" + postId, null)),
                "$.friendsWhoReacted[*].username");
    }

    private List<Boolean> flags(String viewer, String postId) throws Exception {
        String body = body(call(viewer, HttpMethod.GET, "/posts/" + postId, null));
        return List.of(JsonPath.read(body, "$.author.hasActiveStory"), JsonPath.read(body, "$.author.hasUnseenStory"));
    }

    private Object top(String viewer, String postId, String path) throws Exception {
        return JsonPath.read(body(call(viewer, HttpMethod.GET, "/posts/" + postId, null)), path);
    }

    private String comment(String user, String postId, String text) throws Exception {
        MvcResult result = call(user, HttpMethod.POST, "/posts/" + postId + "/comments", "{\"text\":\"" + text + "\"}");
        assertThat(result.getResponse().getStatus()).as(body(result)).isEqualTo(201);
        return read(result, "$.id");
    }

    private void likes(String commentId, int count) {
        jdbc.update("update comments set like_count = ? where id = ?::uuid", count, commentId);
    }

    private String c2Id(String username) {
        return jdbc.queryForObject("select id::text from users where username = ?", String.class, username);
    }

    private void react(String postId, String userId, int minutesAgo) {
        jdbc.update("update post_likes set created_at = now() - make_interval(mins => ?) where post_id = ?::uuid and user_id = ?::uuid",
                minutesAgo, postId, userId);
    }

    private void follow(String followerId, String followedId, String status) {
        jdbc.update("insert into follows (follower_id, followed_id, status, accepted_at) values (?::uuid, ?::uuid, ?, now()) "
                + "on conflict (follower_id, followed_id) do update set status = excluded.status", followerId, followedId, status);
    }

    private String name(String prefix) {
        return "t" + prefix + run;
    }

    private String signUp(String user) throws Exception {
        MvcResult result = call(user, HttpMethod.POST, "/me/sync",
                "{\"username\":\"%s\",\"displayName\":\"%s\",\"dateOfBirth\":\"%s\",\"termsAccepted\":true}"
                        .formatted(user, user, BIRTHDAY));
        assertThat(result.getResponse().getStatus()).as(body(result)).isEqualTo(200);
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

    private String body(MvcResult result) throws Exception {
        return result.getResponse().getContentAsString(StandardCharsets.UTF_8);
    }

    private String read(MvcResult result, String path) throws Exception {
        return JsonPath.read(body(result), path);
    }
}
