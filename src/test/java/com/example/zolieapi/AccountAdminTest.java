package com.example.zolieapi;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;

import com.example.zolieapi.service.impl.DataExportWriter;
import com.jayway.jsonpath.JsonPath;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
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
class AccountAdminTest {

    private static final String API = "/api/v1";
    private static final String ADULT_BIRTHDAY = "1998-04-12";

    private final String run = UUID.randomUUID().toString().substring(0, 8);
    private final List<String> createdUsers = new ArrayList<>();

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private DataExportWriter dataExportWriter;

    @AfterAll
    void deleteTestUsers() throws Exception {
        for (String user : createdUsers) {
            call(user, HttpMethod.DELETE, "/me", null);
        }
    }

    @Test
    void onlyAdminsCanUseTheAdminConsoleAndEveryActionIsLogged() throws Exception {
        String member = name("mem");
        String admin = name("adm") + ":admin";
        String memberId = read(signUp(member), "$.id");
        signUp(admin);
        String fakeId = UUID.randomUUID().toString();
        String action = "{\"action\":\"verify\",\"note\":\"Known artist\"}";

        List<MvcResult> refused = List.of(
                call(member, HttpMethod.GET, "/admin/users", null),
                call(member, HttpMethod.GET, "/admin/users/" + memberId, null),
                call(member, HttpMethod.POST, "/admin/users/" + memberId + "/actions", action),
                call(member, HttpMethod.GET, "/admin/actions", null),
                call(member, HttpMethod.GET, "/admin/stats", null),
                call(member, HttpMethod.GET, "/admin/reports", null),
                call(member, HttpMethod.POST, "/admin/reports/" + fakeId + "/actions", "{\"action\":\"dismiss\"}"));
        assertThat(refused).allSatisfy(result -> assertThat(result.getResponse().getStatus()).isEqualTo(403));

        MvcResult verified = call(admin, HttpMethod.POST, "/admin/users/" + memberId + "/actions", action);
        assertThat(verified.getResponse().getStatus()).isEqualTo(200);
        assertThat(JsonPath.<Boolean>read(body(verified), "$.verified")).isTrue();
        assertThat(JsonPath.<Boolean>read(body(call(member, HttpMethod.GET, "/users/" + member, null)), "$.verified"))
                .isTrue();

        String log = body(call(admin, HttpMethod.GET, "/admin/actions?limit=50", null));
        List<Map<String, Object>> entries = JsonPath.read(log,
                "$.items[?(@.targetId == '" + memberId + "' && @.action == 'verify_user')]");
        assertThat(entries).hasSize(1);
        assertThat(entries.getFirst().get("note")).isEqualTo("Known artist");

        String path = "/admin/users/" + memberId + "/actions";
        assertThat(call(admin, HttpMethod.POST, path, "{\"action\":\"suspend\"}").getResponse().getStatus()).isEqualTo(200);
        assertThat(call(member, HttpMethod.GET, "/notifications", null).getResponse().getStatus()).isEqualTo(403);
        assertThat(call(admin, HttpMethod.POST, path, "{\"action\":\"unsuspend\"}").getResponse().getStatus()).isEqualTo(200);
        assertThat(JsonPath.<List<String>>read(body(call(member, HttpMethod.GET, "/notifications", null)), "$.items[*].type"))
                .contains("account_verified", "moderation_notice", "account_restored");

        MvcResult search = call(admin, HttpMethod.GET, "/admin/users?q=" + member + "&verified=true", null);
        assertThat(JsonPath.<List<String>>read(body(search), "$.items[*].id")).containsExactly(memberId);
        assertThat(call(admin, HttpMethod.GET, "/admin/stats", null).getResponse().getStatus()).isEqualTo(200);
    }

    @Test
    void deactivationHidesTheAccountUntilItIsReactivated() throws Exception {
        String owner = name("own");
        String fan = name("fan");
        signUp(owner);
        signUp(fan);
        String postId = read(call(owner, HttpMethod.POST, "/posts", "{\"type\":\"text\",\"caption\":\"hello\"}"), "$.id");
        assertThat(call(fan, HttpMethod.GET, "/posts/" + postId, null).getResponse().getStatus()).isEqualTo(200);

        assertThat(call(owner, HttpMethod.POST, "/me/deactivate", null).getResponse().getStatus()).isEqualTo(204);

        assertThat(call(fan, HttpMethod.GET, "/posts/" + postId, null).getResponse().getStatus()).isEqualTo(404);
        assertThat(call(fan, HttpMethod.GET, "/users/" + owner, null).getResponse().getStatus()).isEqualTo(404);
        MvcResult blocked = call(owner, HttpMethod.POST, "/posts", "{\"type\":\"text\",\"caption\":\"x\"}");
        assertThat(blocked.getResponse().getStatus()).isEqualTo(403);
        assertThat(read(blocked, "$.code")).isEqualTo("ACCOUNT_DEACTIVATED");

        MvcResult me = call(owner, HttpMethod.GET, "/me", null);
        assertThat(read(me, "$.status")).isEqualTo("active");
        assertThat(call(fan, HttpMethod.GET, "/posts/" + postId, null).getResponse().getStatus()).isEqualTo(200);
    }

    @Test
    void dataExportBelongsOnlyToItsOwnerAndIsLimitedToOnePerDay() throws Exception {
        String owner = name("exp");
        String other = name("oth");
        String ownerId = read(signUp(owner), "$.id");
        String otherId = read(signUp(other), "$.id");
        call(owner, HttpMethod.POST, "/posts", "{\"type\":\"text\",\"caption\":\"export me\"}");
        call(other, HttpMethod.POST, "/posts", "{\"type\":\"text\",\"caption\":\"not yours\"}");
        String storyId = read(call(owner, HttpMethod.POST, "/stories", "{\"text\":\"my moment\"}"), "$.id");
        call(owner, HttpMethod.POST, "/me/highlights",
                "{\"title\":\"Best bits\",\"storyIds\":[\"" + storyId + "\"]}");
        String otherStoryId = read(call(other, HttpMethod.POST, "/stories", "{\"text\":\"their moment\"}"), "$.id");
        call(owner, HttpMethod.POST, "/stories/" + otherStoryId + "/reactions", "{\"reaction\":\"🔥\"}");
        call(owner, HttpMethod.PUT, "/users/" + otherId + "/mute", "{\"stories\":true}");
        call(owner, HttpMethod.PUT, "/users/" + otherId + "/restrict", null);
        call(owner, HttpMethod.PUT, "/me/hidden-words", "{\"words\":[\"spoiler\"]}");

        MvcResult first = call(owner, HttpMethod.POST, "/me/data-export", null);
        assertThat(first.getResponse().getStatus()).isEqualTo(202);
        MvcResult again = call(owner, HttpMethod.POST, "/me/data-export", null);
        assertThat(again.getResponse().getStatus()).isEqualTo(429);
        assertThat(read(call(other, HttpMethod.GET, "/me/data-export", null), "$.status")).isEqualTo("none");

        String status = null;
        for (int attempt = 0; attempt < 50 && !"ready".equals(status); attempt++) {
            Thread.sleep(200);
            status = read(call(owner, HttpMethod.GET, "/me/data-export", null), "$.status");
        }
        MvcResult ready = call(owner, HttpMethod.GET, "/me/data-export", null);
        assertThat(read(ready, "$.status")).isEqualTo("ready");
        assertThat(read(ready, "$.id")).isEqualTo(read(first, "$.id"));
        assertThat(read(ready, "$.downloadUrl")).contains("exports/" + ownerId + "/");

        Path file = Files.createTempFile("export-test-", ".zip");
        try {
            dataExportWriter.write(UUID.fromString(ownerId), file);
            Map<String, String> entries = unzip(file);
            assertThat(entries).containsKeys("profile.json", "settings.json", "posts.json", "messages.json",
                    "followers.json", "following.json", "saved.json");
            assertThat(entries.get("profile.json")).contains(owner);
            assertThat(entries.get("posts.json")).contains("export me").doesNotContain("not yours");
            assertThat(entries.get("stories.json")).contains("my moment").doesNotContain("their moment");
            assertThat(entries.get("highlights.json")).contains("Best bits", "my moment");
            assertThat(entries.get("story-reactions.json")).contains("🔥", other);
            assertThat(entries.get("muted.json")).contains(other);
            assertThat(entries.get("restricted.json")).contains(other);
            assertThat(entries.get("settings.json")).contains("spoiler");
        } finally {
            Files.deleteIfExists(file);
        }
    }

    @Test
    void hiddenFollowerListsAreRefusedToOthers() throws Exception {
        String owner = name("hid");
        String visitor = name("vis");
        String ownerId = read(signUp(owner), "$.id");
        signUp(visitor);
        call(owner, HttpMethod.PATCH, "/me/settings", "{\"whoCanSeeFollowers\":\"nobody\"}");

        assertThat(call(visitor, HttpMethod.GET, "/users/" + ownerId + "/followers", null).getResponse().getStatus())
                .isEqualTo(403);
        assertThat(call(visitor, HttpMethod.GET, "/users/" + ownerId + "/following", null).getResponse().getStatus())
                .isEqualTo(403);
        assertThat(call(owner, HttpMethod.GET, "/users/" + ownerId + "/followers", null).getResponse().getStatus())
                .isEqualTo(200);
    }

    private Map<String, String> unzip(Path file) throws Exception {
        Map<String, String> entries = new HashMap<>();
        try (ZipInputStream zip = new ZipInputStream(Files.newInputStream(file))) {
            ZipEntry entry;
            while ((entry = zip.getNextEntry()) != null) {
                entries.put(entry.getName(), new String(zip.readAllBytes(), StandardCharsets.UTF_8));
            }
        }
        return entries;
    }

    private String name(String prefix) {
        return "t" + prefix + run;
    }

    private MvcResult signUp(String user) throws Exception {
        String username = user.replace(":admin", "");
        MvcResult result = call(user, HttpMethod.POST, "/me/sync",
                "{\"username\":\"%s\",\"displayName\":\"%s\",\"dateOfBirth\":\"%s\",\"termsAccepted\":true}"
                        .formatted(username, username, ADULT_BIRTHDAY));
        assertThat(result.getResponse().getStatus()).isEqualTo(200);
        createdUsers.add(user);
        return result;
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
