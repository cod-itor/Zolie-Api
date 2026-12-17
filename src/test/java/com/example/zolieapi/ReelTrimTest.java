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
class ReelTrimTest {

    private static final String API = "/api/v1";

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
    void longSourceNeedsATrimToFitNinetySeconds() throws Exception {
        String user = signUp("tra");

        MvcResult tooLong = call(user, HttpMethod.POST, "/reels", "{\"videoMediaId\":\"" + uploadReel(user) + "\"}");
        assertThat(tooLong.getResponse().getStatus()).isEqualTo(422);
        assertThat(JsonPath.<String>read(body(tooLong), "$.code")).isEqualTo("RULE_VIOLATION");

        MvcResult trimmed = call(user, HttpMethod.POST, "/reels", "{\"videoMediaId\":\"" + uploadReel(user)
                + "\",\"trimStartMs\":10000,\"trimEndMs\":40000,\"coverTimeMs\":20000}");
        assertThat(trimmed.getResponse().getStatus()).isEqualTo(201);
        assertThat(JsonPath.<Integer>read(body(trimmed), "$.durationMs")).isEqualTo(30000);
    }

    @Test
    void badTrimRangesAndCoversAreRefused() throws Exception {
        String user = signUp("trb");

        assertThat(createWith(user, "\"trimStartMs\":40000,\"trimEndMs\":40000")).isEqualTo(422);
        assertThat(createWith(user, "\"trimStartMs\":50000,\"trimEndMs\":20000")).isEqualTo(422);
        assertThat(createWith(user, "\"trimStartMs\":0,\"trimEndMs\":400000")).isEqualTo(422);
        assertThat(createWith(user, "\"trimStartMs\":10000,\"trimEndMs\":40000,\"coverTimeMs\":5000")).isEqualTo(422);
        assertThat(createWith(user, "\"trimStartMs\":10000,\"trimEndMs\":40000,\"coverTimeMs\":41000")).isEqualTo(422);
    }

    private int createWith(String user, String fields) throws Exception {
        return call(user, HttpMethod.POST, "/reels", "{\"videoMediaId\":\"" + uploadReel(user) + "\"," + fields + "}")
                .getResponse().getStatus();
    }

    private String uploadReel(String user) throws Exception {
        MvcResult upload = call(user, HttpMethod.POST, "/media/upload-url",
                "{\"kind\":\"video\",\"mimeType\":\"video/mp4\",\"sizeBytes\":5000000,\"purpose\":\"reel\",\"durationMs\":300000}");
        assertThat(upload.getResponse().getStatus()).as(body(upload)).isEqualTo(201);
        String mediaId = JsonPath.read(body(upload), "$.mediaId");
        assertThat(call(user, HttpMethod.POST, "/media/" + mediaId + "/complete", null).getResponse().getStatus())
                .isEqualTo(200);
        return mediaId;
    }

    private String signUp(String prefix) throws Exception {
        String user = "t" + prefix + run;
        String json = "{\"username\":\"%s\",\"displayName\":\"%s\",\"dateOfBirth\":\"1998-04-12\",\"termsAccepted\":true}"
                .formatted(user, user);
        assertThat(call(user, HttpMethod.POST, "/me/sync", json).getResponse().getStatus()).isEqualTo(200);
        createdUsers.add(user);
        return user;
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
