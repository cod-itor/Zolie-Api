package com.example.zolieapi;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;

import com.example.zolieapi.repository.MediaAssetRepository;
import com.example.zolieapi.service.PushService;
import com.jayway.jsonpath.JsonPath;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

@SpringBootTest(properties = "zolie.auth.dev-tokens-enabled=true")
@AutoConfigureMockMvc
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class ChatVideoTest {

    private static final String API = "/api/v1";

    private final String run = UUID.randomUUID().toString().substring(0, 8);
    private final List<String> users = new ArrayList<>();

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private MediaAssetRepository mediaAssetRepository;

    @MockitoBean
    private PushService pushService;

    @AfterAll
    void deleteUsers() throws Exception {
        for (String user : users) {
            call(user, HttpMethod.DELETE, "/me", null);
        }
    }

    @Test
    void videoMessageCarriesPosterDurationAndSizeAndAppearsInTheMediaList() throws Exception {
        Chat chat = chat("vh");
        UUID media = insertMedia(chat.aId(), "video", "chat", 12_000, "k/vid-" + run + "-1", "k/vid-" + run + "-1.poster.jpg");

        MvcResult sent = send(chat.a(), chat.id(), "video", media);

        assertThat(sent.getResponse().getStatus()).as(body(sent)).isEqualTo(201);
        String body = body(sent);
        assertThat((String) JsonPath.read(body, "$.type")).isEqualTo("video");
        assertThat((String) JsonPath.read(body, "$.media.kind")).isEqualTo("video");
        assertThat((Integer) JsonPath.read(body, "$.media.durationMs")).isEqualTo(12_000);
        assertThat((Integer) JsonPath.read(body, "$.media.width")).isEqualTo(720);
        assertThat((Integer) JsonPath.read(body, "$.media.height")).isEqualTo(1280);
        assertThat((String) JsonPath.read(body, "$.media.posterUrl")).contains(".poster.jpg");
        assertThat((String) JsonPath.read(body, "$.preview")).isEqualTo("🎥 Video");

        String list = body(call(chat.b(), HttpMethod.GET, "/conversations/" + chat.id() + "/media", null));
        assertThat(JsonPath.<List<String>>read(list, "$.items[*].type")).contains("video");
        String messages = body(call(chat.b(), HttpMethod.GET, "/conversations/" + chat.id() + "/messages", null));
        assertThat(JsonPath.<List<String>>read(messages, "$.items[*].preview")).contains("🎥 Video");
    }

    @Test
    void videoMessageNeedsAVideoFromTheSenderForChat() throws Exception {
        Chat chat = chat("vw");
        UUID image = insertMedia(chat.aId(), "image", "chat", null, "k/img-" + run, null);
        UUID audio = insertMedia(chat.aId(), "audio", "chat", 5_000, "k/aud-" + run, null);
        UUID otherPurpose = insertMedia(chat.aId(), "video", "post", 5_000, "k/post-" + run, null);
        UUID notMine = insertMedia(chat.bId(), "video", "chat", 5_000, "k/other-" + run, null);

        assertThat(send(chat.a(), chat.id(), "video", image).getResponse().getStatus()).isEqualTo(422);
        assertThat(send(chat.a(), chat.id(), "video", audio).getResponse().getStatus()).isEqualTo(422);
        assertThat(send(chat.a(), chat.id(), "video", otherPurpose).getResponse().getStatus()).isEqualTo(422);
        assertThat(send(chat.a(), chat.id(), "video", notMine).getResponse().getStatus()).isEqualTo(422);
        assertThat(send(chat.a(), chat.id(), "video", null).getResponse().getStatus()).isEqualTo(400);
        assertThat(send(chat.a(), chat.id(), "clip", null).getResponse().getStatus()).isEqualTo(400);
    }

    @Test
    void chatVideoOverThreeMinutesAndVoiceOverFiveMinutesAreRefusedAtUploadTime() throws Exception {
        String user = signUp("lim");
        String ok = upload(user, "video", "video/mp4", "chat", 100L * 1024 * 1024, 180_000);
        assertThat(JsonPath.<String>read(ok, "$.mediaId")).isNotBlank();

        MvcResult tooLong = uploadRequest(user, "video", "video/mp4", "chat", 10_000_000L, 180_001);
        assertThat(tooLong.getResponse().getStatus()).isEqualTo(422);
        assertThat((String) JsonPath.read(body(tooLong), "$.message")).contains("3 minutes");
        assertThat(uploadRequest(user, "video", "video/mp4", "chat", 100L * 1024 * 1024 + 1, 10_000).getResponse().getStatus())
                .isEqualTo(413);

        assertThat(uploadRequest(user, "audio", "audio/webm", "chat", 1_000_000L, 300_000).getResponse().getStatus()).isEqualTo(201);
        assertThat(uploadRequest(user, "audio", "audio/ogg", "chat", 1_000_000L, 12_000).getResponse().getStatus()).isEqualTo(201);
        assertThat(uploadRequest(user, "audio", "audio/mp4", "chat", 1_000_000L, 12_000).getResponse().getStatus()).isEqualTo(201);
        MvcResult longVoice = uploadRequest(user, "audio", "audio/mp4", "chat", 1_000_000L, 300_001);
        assertThat(longVoice.getResponse().getStatus()).isEqualTo(422);
        assertThat((String) JsonPath.read(body(longVoice), "$.message")).contains("5 minutes");
        assertThat(uploadRequest(user, "audio", "audio/mp4", "chat", 20L * 1024 * 1024 + 1, 12_000).getResponse().getStatus())
                .isEqualTo(413);
    }

    @Test
    void pushPreviewsForVideoAndVoiceUseTheReadableText() throws Exception {
        Chat chat = chat("pp");
        UUID video = insertMedia(chat.aId(), "video", "chat", 20_000, "k/pv-" + run, null);
        UUID voice = insertMedia(chat.aId(), "audio", "chat", 12_000, "k/pa-" + run, null);

        assertThat(send(chat.a(), chat.id(), "video", video).getResponse().getStatus()).isEqualTo(201);
        assertThat(send(chat.a(), chat.id(), "voice", voice).getResponse().getStatus()).isEqualTo(201);

        ArgumentCaptor<Map<String, String>> captor = ArgumentCaptor.forClass(Map.class);
        verify(pushService, timeout(4000).atLeast(3)).send(eq(UUID.fromString(chat.bId())), captor.capture());
        assertThat(captor.getAllValues()).extracting(data -> data.get("body")).contains("🎥 Video", "🎤 Voice message (0:12)");
    }

    @Test
    void chatVideosAreQueuedForOptimisationAndGetTheirPosterAfterwards() throws Exception {
        Chat chat = chat("op");
        UUID media = insertMedia(chat.aId(), "video", "chat", 20_000, "k/op-" + run, null);
        jdbc.update("update media_assets set optimized_at = null where id = ?", media);

        assertThat(mediaAssetRepository.findNextToOptimize().map(found -> found.getId())).contains(media);
        assertThat(mediaAssetRepository.findNextWithoutPoster().map(found -> found.getId()))
                .isNotEqualTo(java.util.Optional.of(media));

        jdbc.update("update media_assets set optimized_at = now() where id = ?", media);
        assertThat(mediaAssetRepository.findNextToOptimize().map(found -> found.getId()))
                .isNotEqualTo(java.util.Optional.of(media));
        assertThat(mediaAssetRepository.findNextWithoutPoster().map(found -> found.getId())).contains(media);
    }

    @Test
    void theMessagesTableAcceptsTheVideoType() throws Exception {
        Chat chat = chat("mg");
        UUID media = insertMedia(chat.aId(), "video", "chat", 3_000, "k/mg-" + run, null);

        int inserted = jdbc.update("insert into messages (id, conversation_id, sender_id, type, media_id) "
                + "values (?, ?::uuid, ?::uuid, 'video', ?)", UUID.randomUUID(), chat.id(), chat.aId(), media);

        assertThat(inserted).isEqualTo(1);
        assertThat(jdbc.queryForObject("select count(*) from messages where type = 'video' and conversation_id = ?::uuid",
                Integer.class, chat.id())).isEqualTo(1);
    }

    private UUID insertMedia(String ownerId, String kind, String purpose, Integer durationMs, String key, String posterKey) {
        UUID id = UUID.randomUUID();
        jdbc.update("insert into media_assets (id, owner_id, object_key, kind, purpose, mime_type, size_bytes, width, height, "
                        + "duration_ms, status, poster_key, optimized_at) values (?, ?::uuid, ?, ?, ?, ?, 1000, ?, ?, ?, 'ready', ?, now())",
                id, ownerId, key, kind, purpose, kind.equals("video") ? "video/mp4" : kind.equals("audio") ? "audio/mp4" : "image/jpeg",
                kind.equals("audio") ? null : 720, kind.equals("audio") ? null : 1280, durationMs, posterKey);
        return id;
    }

    private MvcResult send(String user, String conversationId, String type, UUID mediaId) throws Exception {
        String json = "{\"type\":\"" + type + "\"" + (mediaId == null ? "" : ",\"mediaId\":\"" + mediaId + "\"") + "}";
        return call(user, HttpMethod.POST, "/conversations/" + conversationId + "/messages", json);
    }

    private String upload(String user, String kind, String mime, String purpose, long size, Integer duration) throws Exception {
        MvcResult result = uploadRequest(user, kind, mime, purpose, size, duration);
        assertThat(result.getResponse().getStatus()).as(body(result)).isEqualTo(201);
        return body(result);
    }

    private MvcResult uploadRequest(String user, String kind, String mime, String purpose, long size, Integer duration) throws Exception {
        return call(user, HttpMethod.POST, "/media/upload-url", "{\"kind\":\"%s\",\"mimeType\":\"%s\",\"sizeBytes\":%d,\"purpose\":\"%s\",\"durationMs\":%d}"
                .formatted(kind, mime, size, purpose, duration));
    }

    private record Chat(String a, String b, String aId, String bId, String id) {
    }

    private Chat chat(String prefix) throws Exception {
        String a = signUp(prefix + "a");
        String b = signUp(prefix + "b");
        String aId = idOf(a);
        String bId = idOf(b);
        call(a, HttpMethod.PUT, "/users/" + bId + "/follow", null);
        call(b, HttpMethod.PUT, "/users/" + aId + "/follow", null);
        MvcResult opened = call(a, HttpMethod.POST, "/conversations", "{\"userId\":\"" + bId + "\"}");
        assertThat(opened.getResponse().getStatus()).as(body(opened)).isIn(200, 201);
        return new Chat(a, b, aId, bId, JsonPath.read(body(opened), "$.id"));
    }

    private String signUp(String prefix) throws Exception {
        String user = "t" + prefix + run;
        String json = "{\"username\":\"%s\",\"displayName\":\"%s\",\"dateOfBirth\":\"1998-04-12\",\"termsAccepted\":true}"
                .formatted(user, user);
        assertThat(call(user, HttpMethod.POST, "/me/sync", json).getResponse().getStatus()).isEqualTo(200);
        users.add(user);
        return user;
    }

    private String idOf(String user) throws Exception {
        return JsonPath.read(body(call(user, HttpMethod.GET, "/me", null)), "$.id");
    }

    private MvcResult call(String user, HttpMethod method, String path, String json) throws Exception {
        MockHttpServletRequestBuilder builder = request(method, API + path);
        builder.header(HttpHeaders.AUTHORIZATION, "Bearer dev:" + user);
        if (json != null) {
            builder.contentType(MediaType.APPLICATION_JSON).content(json);
        }
        return mockMvc.perform(builder).andReturn();
    }

    private static String body(MvcResult result) throws Exception {
        return result.getResponse().getContentAsString(StandardCharsets.UTF_8);
    }
}
