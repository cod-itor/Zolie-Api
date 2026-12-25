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

/** The picture, text or shared item that the Home story cards show for each person in the story tray. */
@SpringBootTest(properties = {"zolie.auth.dev-tokens-enabled=true",
        "spring.jpa.properties.hibernate.generate_statistics=true"})
@AutoConfigureMockMvc
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class StoryPreviewTest {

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

    @Test
    void everyKindOfStoryGetsItsOwnPreview() throws Exception {
        String viewer = name("av");
        signUp(viewer);
        String textAuthor = follow(viewer, name("at"));
        String imageAuthor = follow(viewer, name("ai"));
        String posterAuthor = follow(viewer, name("ap"));
        String noPosterAuthor = follow(viewer, name("an"));
        String postAuthor = follow(viewer, name("as"));
        String reelAuthor = follow(viewer, name("ar"));
        String textPostAuthor = follow(viewer, name("ax"));

        call(textAuthor, HttpMethod.POST, "/stories", "{\"text\":\"" + "w".repeat(120) + "\",\"textBackground\":\"purple\"}");
        UUID image = media(imageAuthor, "image", "story", null);
        story(imageAuthor, "{\"mediaId\":\"" + image + "\"}");
        UUID withPoster = media(posterAuthor, "video", "story", "k/poster-" + run + ".poster.jpg");
        story(posterAuthor, "{\"mediaId\":\"" + withPoster + "\"}");
        UUID withoutPoster = media(noPosterAuthor, "video", "story", null);
        story(noPosterAuthor, "{\"mediaId\":\"" + withoutPoster + "\"}");
        UUID postImage = media(postAuthor, "image", "post", null);
        String postId = read(call(postAuthor, HttpMethod.POST, "/posts",
                "{\"type\":\"photo\",\"caption\":\"shared\",\"mediaIds\":[\"" + postImage + "\"]}"), "$.id");
        story(postAuthor, "{\"sharedPostId\":\"" + postId + "\"}");
        String reelId = reel(reelAuthor);
        story(reelAuthor, "{\"sharedReelId\":\"" + reelId + "\"}");
        String plainPost = read(call(textPostAuthor, HttpMethod.POST, "/posts", "{\"type\":\"text\",\"caption\":\"words\"}"), "$.id");
        story(textPostAuthor, "{\"sharedPostId\":\"" + plainPost + "\"}");

        String body = body(call(viewer, HttpMethod.GET, "/stories/feed", null));

        assertThat(preview(body, textAuthor, "kind")).isEqualTo("text");
        assertThat((String) preview(body, textAuthor, "text")).hasSize(80);
        assertThat(preview(body, textAuthor, "textBackground")).isEqualTo("purple");
        assertThat(preview(body, textAuthor, "thumbnailUrl")).isNull();

        assertThat(preview(body, imageAuthor, "kind")).isEqualTo("image");
        assertThat((String) preview(body, imageAuthor, "thumbnailUrl")).contains("story-" + run);
        assertThat(preview(body, imageAuthor, "text")).isNull();
        assertThat(preview(body, imageAuthor, "textBackground")).isNull();

        assertThat(preview(body, posterAuthor, "kind")).isEqualTo("video");
        assertThat((String) preview(body, posterAuthor, "thumbnailUrl")).contains("poster-" + run);
        assertThat(preview(body, noPosterAuthor, "kind")).isEqualTo("video");
        assertThat(preview(body, noPosterAuthor, "thumbnailUrl")).as("no poster yet").isNull();

        assertThat(preview(body, postAuthor, "kind")).isEqualTo("shared");
        assertThat((String) preview(body, postAuthor, "thumbnailUrl")).contains("post-" + run);
        assertThat(preview(body, reelAuthor, "kind")).isEqualTo("shared");
        assertThat((String) preview(body, reelAuthor, "thumbnailUrl")).contains("reel_thumbnail-" + run);
        assertThat(preview(body, textPostAuthor, "kind")).isEqualTo("shared");
        assertThat(preview(body, textPostAuthor, "thumbnailUrl")).as("a post without a picture").isNull();

        for (String author : List.of(textAuthor, imageAuthor, posterAuthor, postAuthor)) {
            assertThat((String) preview(body, author, "storyId")).isNotBlank();
            assertThat((String) preview(body, author, "createdAt")).endsWith("Z");
        }
    }

    @Test
    void previewIsTheFirstUnseenStoryOrTheLatestWhenAllAreSeen() throws Exception {
        String viewer = name("uv");
        signUp(viewer);
        String author = follow(viewer, name("ua"));
        String s1 = story(author, "{\"text\":\"one\"}");
        String s2 = story(author, "{\"text\":\"two\"}");
        String s3 = story(author, "{\"text\":\"three\"}");
        jdbc.update("update stories set created_at = now() - interval '3 hours' where id = ?::uuid", s1);
        jdbc.update("update stories set created_at = now() - interval '2 hours' where id = ?::uuid", s2);
        jdbc.update("update stories set created_at = now() - interval '1 hour' where id = ?::uuid", s3);

        assertThat(previewStory(viewer, author)).as("nothing seen: the first").isEqualTo(s1);
        call(viewer, HttpMethod.POST, "/stories/" + s1 + "/views", null);
        assertThat(previewStory(viewer, author)).as("first seen: the next unseen").isEqualTo(s2);
        call(viewer, HttpMethod.POST, "/stories/" + s3 + "/views", null);
        assertThat(previewStory(viewer, author)).as("the middle one is still unseen").isEqualTo(s2);
        call(viewer, HttpMethod.POST, "/stories/" + s2 + "/views", null);
        assertThat(previewStory(viewer, author)).as("all seen: the latest").isEqualTo(s3);

        String s4 = story(author, "{\"text\":\"four\"}");
        assertThat(previewStory(viewer, author)).as("a new story is unseen").isEqualTo(s4);
    }

    @Test
    void previewOnlyUsesStoriesTheViewerMaySeeAndNeverLeaksASharedPictureTheyCannotSee() throws Exception {
        String viewer = name("pv");
        String viewerId = signUp(viewer);
        String author = follow(viewer, name("pa"));
        String older = story(author, "{\"text\":\"for everyone\"}");
        String newer = story(author, "{\"text\":\"close friends only\",\"audience\":\"close_friends\"}");
        jdbc.update("update stories set created_at = now() - interval '2 hours' where id = ?::uuid", older);
        jdbc.update("update stories set created_at = now() - interval '1 hour' where id = ?::uuid", newer);

        assertThat(previewStory(viewer, author)).as("the close friends story is invisible").isEqualTo(older);
        call(author, HttpMethod.PUT, "/me/close-friends/" + viewerId, null);
        call(viewer, HttpMethod.POST, "/stories/" + older + "/views", null);
        assertThat(previewStory(viewer, author)).as("the only unseen one is the close friends story").isEqualTo(newer);

        String sharer = follow(viewer, name("ps"));
        UUID image = media(sharer, "image", "post", null);
        String postId = read(call(sharer, HttpMethod.POST, "/posts",
                "{\"type\":\"photo\",\"caption\":\"close\",\"visibility\":\"close_friends\",\"mediaIds\":[\"" + image + "\"]}"), "$.id");
        story(sharer, "{\"sharedPostId\":\"" + postId + "\"}");
        String body = body(call(viewer, HttpMethod.GET, "/stories/feed", null));
        assertThat(preview(body, sharer, "kind")).isEqualTo("shared");
        assertThat(preview(body, sharer, "thumbnailUrl")).as("the viewer cannot see that post").isNull();
        assertThat(body).doesNotContain("post-" + run);

        call(sharer, HttpMethod.PUT, "/me/close-friends/" + viewerId, null);
        body = body(call(viewer, HttpMethod.GET, "/stories/feed", null));
        assertThat((String) preview(body, sharer, "thumbnailUrl")).contains("post-" + run);
    }

    @Test
    void yourOwnEntryHasAPreviewOfYourLatestStory() throws Exception {
        String viewer = name("ov");
        signUp(viewer);
        String first = story(viewer, "{\"text\":\"first\"}");
        String second = story(viewer, "{\"text\":\"second\"}");
        jdbc.update("update stories set created_at = now() - interval '2 hours' where id = ?::uuid", first);
        jdbc.update("update stories set created_at = now() - interval '1 hour' where id = ?::uuid", second);

        String body = body(call(viewer, HttpMethod.GET, "/stories/feed", null));

        assertThat(preview(body, viewer, "storyId")).isEqualTo(second);
        assertThat(preview(body, viewer, "text")).isEqualTo("second");
        assertThat(JsonPath.<List<Boolean>>read(body, "$[?(@.user.username == '" + viewer + "')].hasUnseen"))
                .containsExactly(false);
    }

    @Test
    void theNumberOfQueriesDoesNotGrowWithTheNumberOfPeopleInTheTray() throws Exception {
        String wide = name("qw");
        String narrow = name("qn");
        signUp(wide);
        signUp(narrow);
        for (int i = 0; i < 8; i++) {
            String author = name("qa" + i);
            String authorId = signUp(author);
            call(wide, HttpMethod.PUT, "/users/" + authorId + "/follow", null);
            if (i < 2) {
                call(narrow, HttpMethod.PUT, "/users/" + authorId + "/follow", null);
            }
            if (i % 2 == 0) {
                UUID image = media(author, "image", "story", null);
                story(author, "{\"mediaId\":\"" + image + "\"}");
            } else {
                UUID postImage = media(author, "image", "post", null);
                String postId = read(call(author, HttpMethod.POST, "/posts",
                        "{\"type\":\"photo\",\"caption\":\"p\",\"mediaIds\":[\"" + postImage + "\"]}"), "$.id");
                story(author, "{\"sharedPostId\":\"" + postId + "\"}");
            }
        }
        call(wide, HttpMethod.GET, "/stories/feed", null);
        call(narrow, HttpMethod.GET, "/stories/feed", null);
        assertThat((Integer) JsonPath.read(body(call(wide, HttpMethod.GET, "/stories/feed", null)), "$.length()")).isEqualTo(8);
        assertThat((Integer) JsonPath.read(body(call(narrow, HttpMethod.GET, "/stories/feed", null)), "$.length()")).isEqualTo(2);

        long eight = queriesFor(wide, "/stories/feed");
        long two = queriesFor(narrow, "/stories/feed");

        assertThat(two).as("query statistics are switched on").isGreaterThan(3);
        assertThat(eight).as("8 people must use the same number of queries as 2").isEqualTo(two);
    }

    // ---------------------------------------------------------------- helpers

    private Object preview(String body, String username, String field) {
        List<Object> found = JsonPath.read(body, "$[?(@.user.username == '" + username + "')].preview." + field);
        assertThat(found).as("ring and preview of " + username).hasSize(1);
        return found.get(0);
    }

    private String previewStory(String viewer, String author) throws Exception {
        return (String) preview(body(call(viewer, HttpMethod.GET, "/stories/feed", null)), author, "storyId");
    }

    private long queriesFor(String user, String path) throws Exception {
        Statistics statistics = entityManagerFactory.unwrap(SessionFactory.class).getStatistics();
        long before = statistics.getPrepareStatementCount();
        assertThat(call(user, HttpMethod.GET, path, null).getResponse().getStatus()).isEqualTo(200);
        return statistics.getPrepareStatementCount() - before;
    }

    private String story(String author, String json) throws Exception {
        MvcResult result = call(author, HttpMethod.POST, "/stories", json);
        assertThat(result.getResponse().getStatus()).as(body(result)).isEqualTo(201);
        return read(result, "$.id");
    }

    private UUID media(String ownerName, String kind, String purpose, String posterKey) {
        UUID id = UUID.randomUUID();
        String owner = userId(ownerName);
        jdbc.update("insert into media_assets (id, owner_id, object_key, kind, purpose, mime_type, size_bytes, width, height, "
                        + "duration_ms, status, poster_key) values (?, ?::uuid, ?, ?, ?, ?, 1000, 720, 1280, ?, 'ready', ?)",
                id, owner, "k/" + purpose + "-" + run + "-" + id, kind, purpose,
                kind.equals("video") ? "video/mp4" : "image/jpeg", kind.equals("video") ? 8000 : null, posterKey);
        return id;
    }

    private String reel(String authorName) {
        UUID video = media(authorName, "video", "reel", null);
        UUID thumbnail = media(authorName, "image", "reel_thumbnail", null);
        UUID id = UUID.randomUUID();
        jdbc.update("insert into reels (id, author_id, video_id, thumbnail_id, caption, duration_ms, visibility, status) "
                + "values (?, ?::uuid, ?, ?, 'clip', 5000, 'public', 'ready')", id, userId(authorName), video, thumbnail);
        return id.toString();
    }

    private String follow(String viewer, String author) throws Exception {
        String authorId = signUp(author);
        call(viewer, HttpMethod.PUT, "/users/" + authorId + "/follow", null);
        return author;
    }

    private String userId(String username) {
        return jdbc.queryForObject("select id::text from users where username = ?", String.class, username);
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
