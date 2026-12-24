package com.example.zolieapi;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;

import com.jayway.jsonpath.JsonPath;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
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
class NotificationParentsTest {

    private static final String API = "/api/v1";
    private static final AtomicInteger NEXT_IP = new AtomicInteger(1);

    private final String run = UUID.randomUUID().toString().substring(0, 8);

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    void commentLikeOnAPostCarriesThePostId() throws Exception {
        String author = "pa" + run;
        String fan = "pf" + run;
        signUp(author);
        signUp(fan);
        try {
            String postId = read(call(author, HttpMethod.POST, "/posts", "{\"type\":\"text\",\"caption\":\"hello\"}"), "$.id");
            String commentId = read(call(author, HttpMethod.POST, "/posts/" + postId + "/comments", "{\"text\":\"first\"}"), "$.id");
            assertThat(call(fan, HttpMethod.PUT, "/comments/" + commentId + "/like", null).getResponse().getStatus())
                    .isLessThan(300);

            Map<String, Object> flat = notificationOf(author, "/notifications", "comment_like");
            assertThat(flat.get("targetType")).isEqualTo("comment");
            assertThat(flat.get("targetId")).isEqualTo(commentId);
            assertThat(flat.get("postId")).isEqualTo(postId);
            assertThat(flat.get("reelId")).isNull();
            assertThat(flat.get("storyId")).isNull();

            Map<String, Object> grouped = notificationOf(author, "/notifications?grouped=true", "comment_like");
            assertThat(grouped.get("postId")).isEqualTo(postId);
        } finally {
            call(author, HttpMethod.DELETE, "/me", null);
            call(fan, HttpMethod.DELETE, "/me", null);
        }
    }

    @Test
    void commentLikeOnAReelCarriesTheReelId() throws Exception {
        String author = "ra" + run;
        String fan = "rf" + run;
        String authorId = signUp(author);
        signUp(fan);
        try {
            UUID mediaId = UUID.randomUUID();
            UUID reelId = UUID.randomUUID();
            jdbc.update("insert into media_assets (id, owner_id, object_key, kind, purpose, mime_type, size_bytes, status) "
                    + "values (?, ?::uuid, ?, 'video', 'reel', 'video/mp4', 1000, 'ready')", mediaId, authorId, "k/" + mediaId);
            jdbc.update("insert into reels (id, author_id, video_id, duration_ms, status) values (?, ?::uuid, ?, 5000, 'ready')",
                    reelId, authorId, mediaId);
            String commentId = read(call(author, HttpMethod.POST, "/reels/" + reelId + "/comments", "{\"text\":\"nice\"}"), "$.id");
            call(fan, HttpMethod.PUT, "/comments/" + commentId + "/like", null);

            Map<String, Object> flat = notificationOf(author, "/notifications", "comment_like");
            assertThat(flat.get("reelId")).isEqualTo(reelId.toString());
            assertThat(flat.get("postId")).isNull();

            jdbc.update("update comments set deleted_at = now() where id = ?::uuid", commentId);
            assertThat(notificationOf(author, "/notifications", "comment_like").get("reelId")).isNull();
        } finally {
            call(author, HttpMethod.DELETE, "/me", null);
            call(fan, HttpMethod.DELETE, "/me", null);
        }
    }

    @Test
    void stickerAnswerNotificationCarriesTheStoryId() throws Exception {
        String author = "sa" + run;
        String guest = "sg" + run;
        signUp(author);
        signUp(guest);
        try {
            MvcResult story = call(author, HttpMethod.POST, "/stories",
                    "{\"text\":\"ask\",\"textBackground\":\"purple\",\"audience\":\"everyone\","
                            + "\"stickers\":[{\"type\":\"question\",\"prompt\":\"Where?\",\"x\":0.5,\"y\":0.5}]}");
            assertThat(story.getResponse().getStatus()).isEqualTo(201);
            String storyId = read(story, "$.id");
            String stickerId = read(story, "$.stickers[0].id");
            assertThat(call(guest, HttpMethod.POST, "/stories/" + storyId + "/stickers/" + stickerId + "/responses",
                    "{\"text\":\"Paris\"}").getResponse().getStatus()).isEqualTo(201);

            Map<String, Object> flat = notificationOf(author, "/notifications", "sticker_response");
            assertThat(flat.get("targetType")).isEqualTo("story_sticker");
            assertThat(flat.get("targetId")).isEqualTo(stickerId);
            assertThat(flat.get("storyId")).isEqualTo(storyId);
            assertThat(flat.get("postId")).isNull();
        } finally {
            call(author, HttpMethod.DELETE, "/me", null);
            call(guest, HttpMethod.DELETE, "/me", null);
        }
    }

    private Map<String, Object> notificationOf(String user, String path, String type) throws Exception {
        MvcResult result = call(user, HttpMethod.GET, path, null);
        assertThat(result.getResponse().getStatus()).isEqualTo(200);
        List<Map<String, Object>> items = JsonPath.read(body(result), "$.items[?(@.type == '" + type + "')]");
        assertThat(items).isNotEmpty();
        return items.get(0);
    }

    private String signUp(String user) throws Exception {
        MvcResult result = call(user, HttpMethod.POST, "/me/sync",
                "{\"username\":\"%s\",\"displayName\":\"%s\",\"dateOfBirth\":\"1998-04-12\",\"termsAccepted\":true}"
                        .formatted(user, user));
        assertThat(result.getResponse().getStatus()).isEqualTo(200);
        return read(result, "$.id");
    }

    private MvcResult call(String user, HttpMethod method, String path, String json) throws Exception {
        MockHttpServletRequestBuilder builder = request(method, API + path).with(req -> {
            int n = NEXT_IP.getAndIncrement();
            req.setRemoteAddr("10.3." + (n / 256 % 256) + "." + (n % 256));
            return req;
        });
        builder.header(HttpHeaders.AUTHORIZATION, "Bearer dev:" + user);
        if (json != null) {
            builder.contentType(MediaType.APPLICATION_JSON).content(json);
        }
        return mockMvc.perform(builder).andReturn();
    }

    private static String body(MvcResult result) throws Exception {
        return result.getResponse().getContentAsString(StandardCharsets.UTF_8);
    }

    private static String read(MvcResult result, String path) throws Exception {
        return JsonPath.read(body(result), path);
    }
}
