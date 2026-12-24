package com.example.zolieapi;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;

import com.example.zolieapi.dto.response.MediaItemResponse;
import com.example.zolieapi.repository.MediaAssetRepository;
import com.example.zolieapi.service.MediaService;
import com.jayway.jsonpath.JsonPath;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.UUID;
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
class MediaPosterDbTest {

    private static final String API = "/api/v1";

    private final String run = UUID.randomUUID().toString().substring(0, 8);

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private MediaService mediaService;

    @Autowired
    private MediaAssetRepository mediaAssetRepository;

    @Test
    void mediaItemCarriesThePosterUrlOnlyWhenThereIsAPoster() throws Exception {
        String user = "pst" + run;
        String ownerId = signUp(user);
        UUID withPoster = insertVideo(ownerId, "post", "k/with-" + run, "k/with-" + run + ".poster.jpg");
        UUID withoutPoster = insertVideo(ownerId, "story", "k/without-" + run, null);
        try {
            Map<UUID, MediaItemResponse> items = mediaService.items(List.of(withPoster, withoutPoster));

            assertThat(items.get(withPoster).posterUrl()).isNotBlank().contains("with-" + run + ".poster.jpg");
            assertThat(items.get(withPoster).url()).doesNotContain("poster");
            assertThat(items.get(withoutPoster).posterUrl()).isNull();
        } finally {
            call(user, HttpMethod.DELETE, "/me", null);
        }
    }

    @Test
    void newestPostVideoWithoutAPosterIsPickedUp() throws Exception {
        String user = "pck" + run;
        String ownerId = signUp(user);
        UUID video = insertVideo(ownerId, "post", "k/pick-" + run, null);
        try {
            assertThat(mediaAssetRepository.findNextWithoutPoster()).isPresent()
                    .get().satisfies(found -> assertThat(found.getPosterKey()).isNull());
            jdbc.update("update media_assets set poster_key = 'k/p.jpg' where id = ?", video);
            assertThat(mediaAssetRepository.findNextWithoutPoster().map(found -> found.getId())).isNotEqualTo(java.util.Optional.of(video));
            jdbc.update("update media_assets set poster_key = null, poster_attempts = 3 where id = ?", video);
            assertThat(mediaAssetRepository.findNextWithoutPoster().map(found -> found.getId())).isNotEqualTo(java.util.Optional.of(video));
        } finally {
            call(user, HttpMethod.DELETE, "/me", null);
        }
    }

    @Test
    void deletingAVideoQueuesTheFileAndThePosterForRemoval() throws Exception {
        String user = "del" + run;
        String ownerId = signUp(user);
        insertVideo(ownerId, "post", "k/gone-" + run, "k/gone-" + run + ".poster.jpg");

        call(user, HttpMethod.DELETE, "/me", null);

        List<String> queued = jdbc.queryForList("select object_key from media_deletion_queue where object_key like ?",
                String.class, "k/gone-" + run + "%");
        assertThat(queued).containsExactlyInAnyOrder("k/gone-" + run, "k/gone-" + run + ".poster.jpg");
    }

    @Test
    void aVideoWaitsForOptimisationBeforeItsPosterAndIsPickedUpByTheOptimiser() throws Exception {
        String user = "opt" + run;
        String ownerId = signUp(user);
        UUID video = insertVideo(ownerId, "post", "k/opt-" + run, null);
        jdbc.update("update media_assets set optimized_at = null where id = ?", video);
        try {
            assertThat(mediaAssetRepository.findNextWithoutPoster().map(found -> found.getId()))
                    .isNotEqualTo(java.util.Optional.of(video));
            assertThat(mediaAssetRepository.findNextToOptimize().map(found -> found.getId())).contains(video);

            jdbc.update("update media_assets set optimize_attempts = 3 where id = ?", video);
            assertThat(mediaAssetRepository.findNextToOptimize().map(found -> found.getId()))
                    .isNotEqualTo(java.util.Optional.of(video));
            assertThat(mediaAssetRepository.findNextWithoutPoster().map(found -> found.getId())).contains(video);
        } finally {
            call(user, HttpMethod.DELETE, "/me", null);
        }
    }

    private UUID insertVideo(String ownerId, String purpose, String key, String posterKey) {
        UUID id = UUID.randomUUID();
        jdbc.update("insert into media_assets (id, owner_id, object_key, kind, purpose, mime_type, size_bytes, status, poster_key) "
                + "values (?, ?::uuid, ?, 'video', ?, 'video/mp4', 1000, 'ready', ?)", id, ownerId, key, purpose, posterKey);
        jdbc.update("update media_assets set optimized_at = now() where id = ?", id);
        return id;
    }

    private String signUp(String user) throws Exception {
        MvcResult result = call(user, HttpMethod.POST, "/me/sync",
                "{\"username\":\"%s\",\"displayName\":\"%s\",\"dateOfBirth\":\"1998-04-12\",\"termsAccepted\":true}"
                        .formatted(user, user));
        assertThat(result.getResponse().getStatus()).isEqualTo(200);
        return JsonPath.read(result.getResponse().getContentAsString(StandardCharsets.UTF_8), "$.id");
    }

    private MvcResult call(String user, HttpMethod method, String path, String json) throws Exception {
        MockHttpServletRequestBuilder builder = request(method, API + path);
        builder.header(HttpHeaders.AUTHORIZATION, "Bearer dev:" + user);
        if (json != null) {
            builder.contentType(MediaType.APPLICATION_JSON).content(json);
        }
        return mockMvc.perform(builder).andReturn();
    }
}
