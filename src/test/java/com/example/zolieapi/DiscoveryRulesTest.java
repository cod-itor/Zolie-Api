package com.example.zolieapi;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;

import com.example.zolieapi.service.ScoreService;
import com.jayway.jsonpath.JsonPath;
import java.net.URLEncoder;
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
class DiscoveryRulesTest {

    private static final String API = "/api/v1";
    private static final String ADULT_BIRTHDAY = "1996-02-20";
    private static final int MAX_PAGES = 40;

    private final String run = UUID.randomUUID().toString().substring(0, 8);
    private final List<String> createdUsers = new ArrayList<>();

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ScoreService scoreService;

    @AfterAll
    void deleteTestUsers() throws Exception {
        for (String user : createdUsers) {
            call(user, HttpMethod.DELETE, "/me", null);
        }
    }

    @Test
    void newUserWhoFollowsNobodyStillGetsAHomeFeed() throws Exception {
        String author = name("cold");
        String newcomer = name("newb");
        signUp(author);
        signUp(newcomer);
        String postId = post(author, "{\"type\":\"text\",\"caption\":\"first day in Kampot #travel\"}");

        List<String> feed = list(call(newcomer, HttpMethod.GET, "/feed/home", null), "$.items[*].id");

        assertThat(feed).isNotEmpty();
        assertThat(allPages(newcomer, "/feed/home?limit=50")).contains(postId);
    }

    @Test
    void blockedPrivateHiddenAndCloseFriendsContentNeverLeaksIntoDiscovery() throws Exception {
        String viewer = name("view");
        String blocked = name("blkd");
        String locked = name("lock");
        String friend = name("frnd");
        String viewerId = signUp(viewer);
        String blockedId = signUp(blocked);
        String lockedId = signUp(locked);
        signUp(friend);
        call(viewer, HttpMethod.PATCH, "/me", "{\"city\":\"Siem Reap\"}");
        call(locked, HttpMethod.PATCH, "/me/settings", "{\"isPrivate\":true}");
        String place = text(call(null, HttpMethod.GET, "/places?q=Angkor", null), "$[0].id");

        List<String> leaks = new ArrayList<>();
        leaks.add(post(blocked, publicPostAt(place, "blocked #streetfood")));
        leaks.add(post(locked, publicPostAt(place, "private account #streetfood")));
        leaks.add(post(friend, "{\"type\":\"text\",\"caption\":\"cf #streetfood\",\"visibility\":\"close_friends\"}"));
        leaks.add(post(friend, "{\"type\":\"text\",\"caption\":\"fo #streetfood\",\"visibility\":\"followers\"}"));
        String hidden = post(friend, publicPostAt(place, "hidden #streetfood"));
        leaks.add(hidden);
        String visible = post(friend, publicPostAt(place, "visible #streetfood"));
        for (int i = 0; i < 5; i++) {
            call(blocked, HttpMethod.PUT, "/posts/" + leaks.get(0) + "/like", null);
            call(friend, HttpMethod.POST, "/posts/" + leaks.get(1) + "/comments", "{\"text\":\"wow " + i + "\"}");
        }
        call(viewer, HttpMethod.PUT, "/hashtags/streetfood/follow", null);
        call(viewer, HttpMethod.PUT, "/posts/" + hidden + "/hide", null);
        call(viewer, HttpMethod.PUT, "/users/" + blockedId + "/block", null);
        scoreService.refresh();

        List<String> forYou = allPages(viewer, "/feed/home?limit=50");
        List<String> nearby = allPages(viewer, "/feed/home?tab=nearby&limit=50");
        List<String> explore = allPages(viewer, "/explore?limit=50");
        List<String> placePosts = allPages(viewer, "/places/" + place + "/posts?limit=50");

        assertThat(forYou).contains(visible).doesNotContainAnyElementsOf(leaks).doesNotHaveDuplicates();
        assertThat(nearby).contains(visible).doesNotContainAnyElementsOf(leaks);
        assertThat(explore).doesNotContainAnyElementsOf(leaks);
        assertThat(placePosts).contains(visible).doesNotContainAnyElementsOf(leaks);

        List<String> suggested = list(call(viewer, HttpMethod.GET, "/users/suggested?limit=50", null),
                "$.items[*].user.id");
        List<String> onboarding = list(call(viewer, HttpMethod.GET, "/onboarding/suggested-follows", null),
                "$.groups[*].items[*].user.id");
        assertThat(suggested).doesNotContain(blockedId, viewerId);
        assertThat(onboarding).doesNotContain(blockedId, viewerId, lockedId);
    }

    @Test
    void creatorSharingAnInterestIsSuggestedForThatInterestEvenWithoutPosts() throws Exception {
        String newcomer = name("intn");
        String creator = name("intc");
        signUp(newcomer);
        String creatorId = signUp(creator);
        String food = interestId("Food");
        call(creator, HttpMethod.PUT, "/me/interests",
                "{\"interestIds\":[%s,%s,%s]}".formatted(food, interestId("Pets"), interestId("Gaming")));
        call(creator, HttpMethod.PATCH, "/me", "{\"city\":\"Phnom Penh\"}");
        call(newcomer, HttpMethod.PATCH, "/me", "{\"city\":\"phnom penh\"}");
        call(newcomer, HttpMethod.PUT, "/me/interests",
                "{\"interestIds\":[%s,%s,%s]}".formatted(food, interestId("Travel"), interestId("Coffee")));

        MvcResult people = call(newcomer, HttpMethod.GET, "/users/suggested?limit=50", null);
        MvcResult onboarding = call(newcomer, HttpMethod.GET, "/onboarding/suggested-follows", null);

        String item = "[?(@.user.id == '" + creatorId + "')]";
        assertThat(list(people, "$.items" + item + ".reason")).containsExactly("interest");
        assertThat(list(people, "$.items" + item + ".reasonLabel")).containsExactly("Into Food · Phnom Penh");
        String foodGroup = "$.groups[?(@.interest.id == " + food + ")].items" + item;
        assertThat(list(onboarding, foodGroup + ".reason")).containsExactly("interest");
        assertThat(list(onboarding, foodGroup + ".reasonLabel")).containsExactly("Into Food · Phnom Penh");
    }

    @Test
    void friendsOfFriendsAreSuggestedWithAReason() throws Exception {
        String viewer = name("sugv");
        String middle = name("sugm");
        String target = name("sugt");
        String blocked = name("sugb");
        signUp(viewer);
        String middleId = signUp(middle);
        String targetId = signUp(target);
        String blockedId = signUp(blocked);
        call(viewer, HttpMethod.PUT, "/users/" + middleId + "/follow", null);
        call(middle, HttpMethod.PUT, "/users/" + targetId + "/follow", null);
        call(middle, HttpMethod.PUT, "/users/" + blockedId + "/follow", null);
        call(viewer, HttpMethod.PUT, "/users/" + blockedId + "/block", null);

        MvcResult result = call(viewer, HttpMethod.GET, "/users/suggested?limit=50", null);

        List<String> ids = list(result, "$.items[*].user.id");
        assertThat(ids).contains(targetId).doesNotContain(blockedId, middleId);
        assertThat(list(result, "$.items[?(@.user.id == '" + targetId + "')].reason")).containsExactly("mutual");
        assertThat(list(result, "$.items[?(@.user.id == '" + targetId + "')].user.followStatus")).containsExactly("none");
    }

    @Test
    void mutedAccountsLeaveFeedsAndSuggestionsButNotTheirProfile() throws Exception {
        String viewer = name("mutv");
        String muted = name("mutm");
        String middle = name("mutx");
        String stranger = name("muts");
        signUp(viewer);
        String mutedId = signUp(muted);
        String middleId = signUp(middle);
        String strangerId = signUp(stranger);
        call(viewer, HttpMethod.PATCH, "/me", "{\"city\":\"Siem Reap\"}");
        String place = text(call(null, HttpMethod.GET, "/places?q=Angkor", null), "$[0].id");
        call(viewer, HttpMethod.PUT, "/users/" + middleId + "/follow", null);
        call(viewer, HttpMethod.PUT, "/users/" + mutedId + "/follow", null);
        call(middle, HttpMethod.PUT, "/users/" + strangerId + "/follow", null);
        String mutedPost = post(muted, publicPostAt(place, "muted #streetfood"));
        call(viewer, HttpMethod.PUT, "/users/" + mutedId + "/mute", "{\"posts\":true}");
        call(viewer, HttpMethod.PUT, "/users/" + strangerId + "/mute", "{\"stories\":true}");
        scoreService.refresh();

        assertThat(allPages(viewer, "/feed/home?limit=50")).doesNotContain(mutedPost);
        assertThat(allPages(viewer, "/feed/home?tab=following&limit=50")).doesNotContain(mutedPost);
        assertThat(allPages(viewer, "/feed/home?tab=nearby&limit=50")).doesNotContain(mutedPost);
        assertThat(list(call(viewer, HttpMethod.GET, "/users/suggested?limit=50", null), "$.items[*].user.id"))
                .doesNotContain(mutedId, strangerId);
        assertThat(list(call(viewer, HttpMethod.GET, "/users/" + mutedId + "/posts", null), "$.items[*].id"))
                .contains(mutedPost);
    }

    @Test
    void bulkFollowRequestsPrivateAccountsAndCanBeRepeated() throws Exception {
        String fan = name("bulk");
        String open = name("bopn");
        String closed = name("bcls");
        String fanId = signUp(fan);
        String openId = signUp(open);
        String closedId = signUp(closed);
        call(closed, HttpMethod.PATCH, "/me/settings", "{\"isPrivate\":true}");
        String body = "{\"userIds\":[\"%s\",\"%s\",\"%s\"]}".formatted(openId, closedId, fanId);

        MvcResult first = call(fan, HttpMethod.POST, "/me/follows/bulk", body);
        MvcResult second = call(fan, HttpMethod.POST, "/me/follows/bulk", body);

        for (MvcResult result : List.of(first, second)) {
            assertThat(result.getResponse().getStatus()).isEqualTo(200);
            assertThat(list(result, "$.results[*].followStatus")).containsExactly("following", "requested", "none");
        }
        assertThat(number(call(open, HttpMethod.GET, "/me", null), "$.followerCount")).isEqualTo(1);
    }

    @Test
    void guestSearchOnlyShowsPublicAccountsWithoutViewerFields() throws Exception {
        String hidden = name("gsrp");
        String shown = name("gsro");
        signUp(hidden);
        signUp(shown);
        call(hidden, HttpMethod.PATCH, "/me/settings", "{\"isPrivate\":true}");
        post(hidden, "{\"type\":\"text\",\"caption\":\"guestsearch" + run + "\"}");

        MvcResult users = call(null, HttpMethod.GET, "/search?q=" + run, null);
        MvcResult posts = call(null, HttpMethod.GET, "/search?type=posts&q=guestsearch" + run, null);

        assertThat(users.getResponse().getStatus()).isEqualTo(200);
        assertThat(list(users, "$.items[*].username")).contains(shown).doesNotContain(hidden);
        assertThat(list(users, "$.items[*].followStatus")).containsOnlyNulls();
        assertThat(list(posts, "$.items[*].id")).isEmpty();
    }

    private List<String> allPages(String user, String path) throws Exception {
        List<String> ids = new ArrayList<>();
        String cursor = null;
        for (int page = 0; page < MAX_PAGES; page++) {
            String url = cursor == null ? path : path + "&cursor=" + URLEncoder.encode(cursor, StandardCharsets.UTF_8);
            MvcResult result = call(user, HttpMethod.GET, url, null);
            assertThat(result.getResponse().getStatus()).isEqualTo(200);
            List<String> items = list(result, "$.items[*].post.id");
            ids.addAll(items.isEmpty() ? list(result, "$.items[*].id") : items);
            cursor = text(result, "$.nextCursor");
            if (cursor == null) {
                break;
            }
        }
        return ids;
    }

    private String interestId(String nameEn) throws Exception {
        List<Integer> ids = JsonPath.read(call(null, HttpMethod.GET, "/interests", null).getResponse()
                .getContentAsString(StandardCharsets.UTF_8), "$[?(@.nameEn == '" + nameEn + "')].id");
        return String.valueOf(ids.get(0));
    }

    private String publicPostAt(String placeId, String caption) {
        return "{\"type\":\"text\",\"caption\":\"%s\",\"placeId\":\"%s\"}".formatted(caption, placeId);
    }

    private String post(String user, String json) throws Exception {
        MvcResult result = call(user, HttpMethod.POST, "/posts", json);
        assertThat(result.getResponse().getStatus()).isEqualTo(201);
        return text(result, "$.id");
    }

    private String name(String prefix) {
        return "d" + prefix + run;
    }

    private String signUp(String user) throws Exception {
        String body = "{\"username\":\"%s\",\"displayName\":\"%s\",\"dateOfBirth\":\"%s\",\"termsAccepted\":true}"
                .formatted(user, user, ADULT_BIRTHDAY);
        MvcResult result = call(user, HttpMethod.POST, "/me/sync", body);
        assertThat(result.getResponse().getStatus()).isEqualTo(200);
        createdUsers.add(user);
        return text(result, "$.id");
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

    private List<String> list(MvcResult result, String path) throws Exception {
        return JsonPath.read(result.getResponse().getContentAsString(StandardCharsets.UTF_8), path);
    }

    private String text(MvcResult result, String path) throws Exception {
        return JsonPath.read(result.getResponse().getContentAsString(StandardCharsets.UTF_8), path);
    }

    private int number(MvcResult result, String path) throws Exception {
        return JsonPath.read(result.getResponse().getContentAsString(StandardCharsets.UTF_8), path);
    }
}
