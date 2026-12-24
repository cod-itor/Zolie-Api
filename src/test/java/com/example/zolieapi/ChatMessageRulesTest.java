package com.example.zolieapi;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;

import com.example.zolieapi.service.event.ConversationChangedEvent;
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
import org.springframework.test.context.event.ApplicationEvents;
import org.springframework.test.context.event.RecordApplicationEvents;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

@SpringBootTest(properties = "zolie.auth.dev-tokens-enabled=true")
@AutoConfigureMockMvc
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@RecordApplicationEvents
class ChatMessageRulesTest {

    private static final String API = "/api/v1";

    private final String run = UUID.randomUUID().toString().substring(0, 8);
    private final List<String> createdUsers = new ArrayList<>();

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private ApplicationEvents events;

    @AfterAll
    void deleteTestUsers() throws Exception {
        for (String user : createdUsers) {
            call(user, HttpMethod.DELETE, "/me", null);
        }
    }

    @Test
    void onlyTheSenderCanEditAndAnUnsentMessageStaysRemoved() throws Exception {
        Chat chat = chat("ea", "eb");
        String messageId = send(chat.a, chat.id, "hello", null);

        MvcResult edited = call(chat.a, HttpMethod.PATCH, "/messages/" + messageId, "{\"text\":\"hello again\"}");
        assertThat(edited.getResponse().getStatus()).isEqualTo(200);
        assertThat(JsonPath.<Boolean>read(body(edited), "$.edited")).isTrue();
        assertThat(JsonPath.<String>read(body(edited), "$.text")).isEqualTo("hello again");
        assertThat(call(chat.b, HttpMethod.PATCH, "/messages/" + messageId, "{\"text\":\"mine now\"}")
                .getResponse().getStatus()).isEqualTo(403);

        assertThat(call(chat.a, HttpMethod.DELETE, "/messages/" + messageId + "?for=everyone", null)
                .getResponse().getStatus()).isEqualTo(204);

        MvcResult list = call(chat.b, HttpMethod.GET, "/conversations/" + chat.id + "/messages", null);
        assertThat(first(list, "$.items[?(@.id=='" + messageId + "')].removed")).isEqualTo(true);
        assertThat(JsonPath.<List<Object>>read(body(list), "$.items[?(@.id=='" + messageId + "')].text"))
                .containsOnlyNulls();
        assertThat(call(chat.a, HttpMethod.PATCH, "/messages/" + messageId, "{\"text\":\"too late\"}")
                .getResponse().getStatus()).isEqualTo(422);
    }

    @Test
    void editAndUnsendWindowsAreEnforcedAndDeleteForMeHidesOnlyForTheSender() throws Exception {
        Chat chat = chat("wa", "wb");
        String old = send(chat.a, chat.id, "old", null);
        age(old, 16);
        assertThat(call(chat.a, HttpMethod.PATCH, "/messages/" + old, "{\"text\":\"edit\"}")
                .getResponse().getStatus()).isEqualTo(422);

        String older = send(chat.a, chat.id, "older", null);
        age(older, 61);
        assertThat(call(chat.a, HttpMethod.DELETE, "/messages/" + older + "?for=everyone", null)
                .getResponse().getStatus()).isEqualTo(422);
        assertThat(call(chat.a, HttpMethod.DELETE, "/messages/" + older + "?for=me", null)
                .getResponse().getStatus()).isEqualTo(204);

        assertThat(ids(chat.a, chat.id)).doesNotContain(older).contains(old);
        assertThat(ids(chat.b, chat.id)).contains(older, old);
    }

    @Test
    void replyShowsTheOriginalAndBecomesUnavailableWhenItIsUnsent() throws Exception {
        Chat chat = chat("ra", "rb");
        String original = send(chat.a, chat.id, "the original", null);
        String reply = send(chat.b, chat.id, "a reply", original);

        MvcResult before = call(chat.a, HttpMethod.GET, "/conversations/" + chat.id + "/messages", null);
        assertThat(first(before, "$.items[?(@.id=='" + reply + "')].replyTo.text")).isEqualTo("the original");

        call(chat.a, HttpMethod.DELETE, "/messages/" + original + "?for=everyone", null);

        MvcResult after = call(chat.b, HttpMethod.GET, "/conversations/" + chat.id + "/messages", null);
        assertThat(first(after, "$.items[?(@.id=='" + reply + "')].replyTo.unavailable")).isEqualTo(true);
    }

    @Test
    void deletingAnAccountTellsTheOtherPersonTheChatWasRemoved() throws Exception {
        Chat chat = chat("rma", "rmb");
        send(chat.a(), chat.id(), "hello", null);
        String remaining = idOf(chat.a());

        assertThat(call(chat.b(), HttpMethod.DELETE, "/me", null).getResponse().getStatus()).isEqualTo(204);

        List<ConversationChangedEvent> removed = events.stream(ConversationChangedEvent.class)
                .filter(event -> event.conversationId().toString().equals(chat.id()))
                .filter(event -> ConversationChangedEvent.REMOVED.equals(event.event()))
                .toList();
        assertThat(removed).hasSize(1);
        assertThat(removed.get(0).recipientIds()).containsExactly(UUID.fromString(remaining));
        assertThat(call(chat.a(), HttpMethod.GET, "/conversations/" + chat.id() + "/messages", null).getResponse()
                .getStatus()).isEqualTo(404);
    }

    private Object first(MvcResult result, String path) throws Exception {
        List<Object> found = JsonPath.read(body(result), path);
        assertThat(found).hasSize(1);
        return found.get(0);
    }

    private record Chat(String a, String b, String id) {
    }

    private Chat chat(String first, String second) throws Exception {
        String a = signUp(first);
        String b = signUp(second);
        call(a, HttpMethod.PUT, "/users/" + idOf(b) + "/follow", null);
        call(b, HttpMethod.PUT, "/users/" + idOf(a) + "/follow", null);
        MvcResult opened = call(a, HttpMethod.POST, "/conversations", "{\"userId\":\"" + idOf(b) + "\"}");
        assertThat(opened.getResponse().getStatus()).as(body(opened)).isIn(200, 201);
        return new Chat(a, b, JsonPath.read(body(opened), "$.id"));
    }

    private String send(String user, String conversationId, String text, String replyTo) throws Exception {
        String json = "{\"type\":\"text\",\"text\":\"" + text + "\""
                + (replyTo == null ? "" : ",\"replyToMessageId\":\"" + replyTo + "\"") + "}";
        MvcResult sent = call(user, HttpMethod.POST, "/conversations/" + conversationId + "/messages", json);
        assertThat(sent.getResponse().getStatus()).as(body(sent)).isEqualTo(201);
        return JsonPath.read(body(sent), "$.id");
    }

    private List<String> ids(String user, String conversationId) throws Exception {
        return JsonPath.read(body(call(user, HttpMethod.GET, "/conversations/" + conversationId + "/messages", null)),
                "$.items[*].id");
    }

    private void age(String messageId, int minutes) {
        jdbcTemplate.update("update messages set created_at = created_at - make_interval(mins => ?) where id = ?",
                minutes, UUID.fromString(messageId));
    }

    private String signUp(String prefix) throws Exception {
        String user = "t" + prefix + run;
        String json = "{\"username\":\"%s\",\"displayName\":\"%s\",\"dateOfBirth\":\"1998-04-12\",\"termsAccepted\":true}"
                .formatted(user, user);
        assertThat(call(user, HttpMethod.POST, "/me/sync", json).getResponse().getStatus()).isEqualTo(200);
        createdUsers.add(user);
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

    private String body(MvcResult result) throws Exception {
        return result.getResponse().getContentAsString(StandardCharsets.UTF_8);
    }
}
