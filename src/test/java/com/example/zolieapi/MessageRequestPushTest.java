package com.example.zolieapi;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.after;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;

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
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

@SpringBootTest(properties = "zolie.auth.dev-tokens-enabled=true")
@AutoConfigureMockMvc
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class MessageRequestPushTest {

    private static final String API = "/api/v1";

    private final String run = UUID.randomUUID().toString().substring(0, 8);
    private final List<String> createdUsers = new ArrayList<>();

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private PushService pushService;

    @AfterAll
    void deleteTestUsers() throws Exception {
        for (String user : createdUsers) {
            call(user, HttpMethod.DELETE, "/me", null);
        }
    }

    @Test
    void firstRequestMessageSendsOneRequestPushAndLaterOnesStaySilentUntilAccepted() throws Exception {
        String sender = signUp("rqs");
        String receiver = signUp("rqr");
        UUID receiverId = UUID.fromString(idOf(receiver));
        String conversationId = open(sender, receiver);
        assertThat(call(receiver, HttpMethod.GET, "/conversations?filter=requests", null).getResponse()
                .getContentAsString(StandardCharsets.UTF_8)).doesNotContain(conversationId);

        send(sender, conversationId, "secret first words");

        ArgumentCaptor<Map<String, String>> first = dataCaptor();
        verify(pushService, timeout(3000).times(1)).send(eq(receiverId), first.capture());
        Map<String, String> data = first.getValue();
        assertThat(data.get("type")).isEqualTo("message_request");
        assertThat(data.get("conversationId")).isEqualTo(conversationId);
        assertThat(data.get("title")).isEqualTo(sender);
        assertThat(data.get("body")).isEqualTo("wants to send you a message");
        assertThat(data.values()).noneMatch(value -> value.contains("secret"));

        send(sender, conversationId, "second message");
        verify(pushService, after(1500).times(1)).send(eq(receiverId), any());

        assertThat(call(receiver, HttpMethod.POST, "/conversations/" + conversationId + "/accept", null)
                .getResponse().getStatus()).isLessThan(300);
        send(sender, conversationId, "after accepting");

        ArgumentCaptor<Map<String, String>> all = dataCaptor();
        verify(pushService, timeout(3000).times(2)).send(eq(receiverId), all.capture());
        assertThat(all.getAllValues().get(1).get("type")).isEqualTo("new_message");
    }

    @Test
    void mutedRecipientGetsNoRequestPush() throws Exception {
        String sender = signUp("mus");
        String receiver = signUp("mur");
        UUID receiverId = UUID.fromString(idOf(receiver));
        String conversationId = open(sender, receiver);
        call(receiver, HttpMethod.PUT, "/conversations/" + conversationId + "/mute", null);

        send(sender, conversationId, "hello");

        verify(pushService, after(1500).never()).send(eq(receiverId), any());
    }

    @SuppressWarnings("unchecked")
    private static ArgumentCaptor<Map<String, String>> dataCaptor() {
        return ArgumentCaptor.forClass(Map.class);
    }

    private String open(String from, String to) throws Exception {
        MvcResult opened = call(from, HttpMethod.POST, "/conversations", "{\"userId\":\"" + idOf(to) + "\"}");
        assertThat(opened.getResponse().getStatus()).as(body(opened)).isIn(200, 201);
        return JsonPath.read(body(opened), "$.id");
    }

    private void send(String user, String conversationId, String text) throws Exception {
        MvcResult sent = call(user, HttpMethod.POST, "/conversations/" + conversationId + "/messages",
                "{\"type\":\"text\",\"text\":\"" + text + "\"}");
        assertThat(sent.getResponse().getStatus()).as(body(sent)).isEqualTo(201);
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

    private static String body(MvcResult result) throws Exception {
        return result.getResponse().getContentAsString(StandardCharsets.UTF_8);
    }
}
