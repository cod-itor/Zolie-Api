package com.example.zolieapi;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;

import com.example.zolieapi.today.TodayFetcher;
import com.example.zolieapi.today.TodayHttp;
import com.example.zolieapi.today.TodayParsers;
import com.example.zolieapi.today.TodayRepository;
import com.example.zolieapi.today.TodayService;
import com.jayway.jsonpath.JsonPath;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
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
import tools.jackson.databind.json.JsonMapper;

@SpringBootTest(properties = "zolie.auth.dev-tokens-enabled=true")
@AutoConfigureMockMvc
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class TodayApiTest {

    private static final String API = "/api/v1";

    private final String run = UUID.randomUUID().toString().substring(0, 8);
    private final List<String> users = new ArrayList<>();
    private final JsonMapper json = JsonMapper.builder().build();

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private TodayService todayService;

    @Autowired
    private TodayRepository todayRepository;

    @Autowired
    private TodayFetcher fetcher;

    @MockitoBean
    private TodayHttp http;

    @BeforeEach
    void clean() {
        jdbc.update("delete from today_values");
        jdbc.update("delete from today_alerts");
        jdbc.update("delete from today_holidays");
        todayService.clearCache();
    }

    @AfterAll
    void deleteUsers() throws Exception {
        for (String user : users) {
            call(user, HttpMethod.DELETE, "/me", null);
        }
    }

    @Test
    void provincesListHasAll25WithCoordinates() throws Exception {
        MvcResult result = call(null, HttpMethod.GET, "/today/provinces", null);

        assertThat(result.getResponse().getStatus()).isEqualTo(200);
        List<String> codes = JsonPath.read(body(result), "$[*].code");
        assertThat(codes).hasSize(25).contains("12", "17", "1", "25").doesNotHaveDuplicates();
        assertThat(JsonPath.<List<Double>>read(body(result), "$[?(@.code == '12')].lat").get(0)).isBetween(11.0, 12.0);
        assertThat(JsonPath.<List<String>>read(body(result), "$[?(@.code == '17')].nameEn")).containsExactly("Siem Reap");
        assertThat(JsonPath.<List<String>>read(body(result), "$[?(@.code == '17')].nameKm").get(0)).isNotBlank();
    }

    @Test
    void emptyPanelHasNullCardsAndEmptyLists() throws Exception {
        MvcResult result = call(null, HttpMethod.GET, "/today", null);

        assertThat(result.getResponse().getStatus()).isEqualTo(200);
        assertThat(result.getResponse().getHeader("Cache-Control")).contains("max-age=60");
        String body = body(result);
        assertThat((String) JsonPath.read(body, "$.province.code")).isEqualTo("12");
        assertThat((String) JsonPath.read(body, "$.province.nameEn")).isEqualTo("Phnom Penh");
        for (String card : List.of("exchange", "weather", "air", "fuel", "gold")) {
            assertThat((Object) JsonPath.read(body, "$." + card)).as(card).isNull();
        }
        assertThat((List<?>) JsonPath.read(body, "$.alerts")).isEmpty();
        assertThat((List<?>) JsonPath.read(body, "$.holidays")).isEmpty();
    }

    @Test
    void provinceDefaultsToTheUsersCityAndFallsBackToPhnomPenh() throws Exception {
        String user = signUp("city");
        assertThat(call(user, HttpMethod.PATCH, "/me", "{\"city\":\"  siem REAP \"}").getResponse().getStatus()).isEqualTo(200);
        todayService.clearCache();
        assertThat((String) JsonPath.read(body(call(user, HttpMethod.GET, "/today", null)), "$.province.code")).isEqualTo("17");

        call(user, HttpMethod.PATCH, "/me", "{\"city\":\"SiemReap\"}");
        assertThat((String) JsonPath.read(body(call(user, HttpMethod.GET, "/today", null)), "$.province.code")).isEqualTo("17");

        call(user, HttpMethod.PATCH, "/me", "{\"city\":\"សៀមរាប\"}");
        assertThat((String) JsonPath.read(body(call(user, HttpMethod.GET, "/today", null)), "$.province.code")).isEqualTo("17");

        call(user, HttpMethod.PATCH, "/me", "{\"city\":\"Atlantis\"}");
        assertThat((String) JsonPath.read(body(call(user, HttpMethod.GET, "/today", null)), "$.province.code")).isEqualTo("12");

        assertThat((String) JsonPath.read(body(call(user, HttpMethod.GET, "/today?province=1", null)), "$.province.code")).isEqualTo("1");
        assertThat(call(user, HttpMethod.GET, "/today?province=ZZ", null).getResponse().getStatus()).isEqualTo(400);
    }

    @Test
    void alertsAreFilteredByProvinceAndTimeAndSortedBySeverity() throws Exception {
        String admin = signUpAdmin("alerts");
        Instant now = Instant.now();
        alert(admin, "info", "Nationwide info", List.of(), now.minus(1, ChronoUnit.HOURS), now.plus(1, ChronoUnit.DAYS));
        alert(admin, "warning", "Siem Reap warning", List.of("17"), now.minus(1, ChronoUnit.HOURS), now.plus(1, ChronoUnit.DAYS));
        alert(admin, "emergency", "Phnom Penh emergency", List.of("12"), now.minus(1, ChronoUnit.HOURS), now.plus(1, ChronoUnit.DAYS));
        alert(admin, "emergency", "Old news", List.of(), now.minus(2, ChronoUnit.DAYS), now.minus(1, ChronoUnit.DAYS));
        alert(admin, "watch", "Not yet", List.of(), now.plus(1, ChronoUnit.DAYS), now.plus(2, ChronoUnit.DAYS));

        List<String> siemReap = JsonPath.read(body(call(null, HttpMethod.GET, "/today?province=17", null)), "$.alerts[*].titleEn");
        List<String> phnomPenh = JsonPath.read(body(call(null, HttpMethod.GET, "/today?province=12", null)), "$.alerts[*].titleEn");
        List<String> kampot = JsonPath.read(body(call(null, HttpMethod.GET, "/today?province=7", null)), "$.alerts[*].titleEn");

        assertThat(siemReap).containsExactly("Siem Reap warning", "Nationwide info");
        assertThat(phnomPenh).containsExactly("Phnom Penh emergency", "Nationwide info");
        assertThat(kampot).containsExactly("Nationwide info");
    }

    @Test
    void adminCanPatchAndDeleteAnAlert() throws Exception {
        String admin = signUpAdmin("patch");
        Instant now = Instant.now();
        String id = alert(admin, "info", "Before", List.of(), now.minus(1, ChronoUnit.HOURS), now.plus(1, ChronoUnit.DAYS));

        MvcResult patched = call(admin, HttpMethod.PATCH, "/admin/today/alerts/" + id, "{\"level\":\"warning\",\"titleEn\":\"After\"}");
        assertThat(patched.getResponse().getStatus()).isEqualTo(200);
        assertThat((String) JsonPath.read(body(patched), "$.level")).isEqualTo("warning");
        assertThat((String) JsonPath.read(body(call(null, HttpMethod.GET, "/today", null)), "$.alerts[0].titleEn")).isEqualTo("After");

        assertThat(call(admin, HttpMethod.PATCH, "/admin/today/alerts/" + id, "{\"level\":\"panic\"}").getResponse().getStatus()).isEqualTo(400);
        assertThat(call(admin, HttpMethod.DELETE, "/admin/today/alerts/" + id, null).getResponse().getStatus()).isEqualTo(204);
        assertThat((List<?>) JsonPath.read(body(call(null, HttpMethod.GET, "/today", null)), "$.alerts")).isEmpty();
        assertThat(call(admin, HttpMethod.DELETE, "/admin/today/alerts/" + id, null).getResponse().getStatus()).isEqualTo(404);
    }

    @Test
    void adminEndpointsNeedTheAdminRole() throws Exception {
        String member = signUp("member");
        String body = "{\"level\":\"info\",\"titleEn\":\"x\",\"sourceName\":\"x\",\"expiresAt\":\"2099-01-01T00:00:00Z\"}";

        assertThat(call(member, HttpMethod.POST, "/admin/today/alerts", body).getResponse().getStatus()).isEqualTo(403);
        assertThat(call(null, HttpMethod.POST, "/admin/today/alerts", body).getResponse().getStatus()).isEqualTo(401);
        assertThat(call(member, HttpMethod.PUT, "/admin/today/fuel",
                "{\"petrolKhr\":4600,\"dieselKhr\":4400,\"effectiveFrom\":\"2027-01-01\"}").getResponse().getStatus()).isEqualTo(403);
        assertThat(call(member, HttpMethod.PUT, "/admin/today/holidays", "{\"year\":2027,\"holidays\":[]}").getResponse().getStatus()).isEqualTo(403);
        assertThat(call(member, HttpMethod.PUT, "/admin/today/exchange", "{\"rates\":[{\"currency\":\"USD\",\"khr\":4100}]}").getResponse().getStatus()).isEqualTo(403);
        assertThat(call(member, HttpMethod.DELETE, "/admin/today/alerts/" + UUID.randomUUID(), null).getResponse().getStatus()).isEqualTo(403);
    }

    @Test
    void fuelIsNullUntilAnAdminSetsIt() throws Exception {
        String admin = signUpAdmin("fuel");
        assertThat((Object) JsonPath.read(body(call(null, HttpMethod.GET, "/today", null)), "$.fuel")).isNull();

        MvcResult put = call(admin, HttpMethod.PUT, "/admin/today/fuel",
                "{\"petrolKhr\":4600,\"dieselKhr\":4400,\"effectiveFrom\":\"2027-01-01\",\"sourceUrl\":\"https://www.commerce.gov.kh\"}");
        assertThat(put.getResponse().getStatus()).isEqualTo(200);

        String today = body(call(null, HttpMethod.GET, "/today", null));
        assertThat((Integer) JsonPath.read(today, "$.fuel.petrolKhr")).isEqualTo(4600);
        assertThat((Integer) JsonPath.read(today, "$.fuel.dieselKhr")).isEqualTo(4400);
        assertThat((String) JsonPath.read(today, "$.fuel.effectiveFrom")).isEqualTo("2027-01-01");
        assertThat((String) JsonPath.read(today, "$.fuel.sourceUrl")).isEqualTo("https://www.commerce.gov.kh");
        assertThat(call(admin, HttpMethod.PUT, "/admin/today/fuel", "{\"petrolKhr\":0,\"dieselKhr\":1,\"effectiveFrom\":\"2027-01-01\"}")
                .getResponse().getStatus()).isEqualTo(400);
    }

    @Test
    void holidaysShowOnlyTheNext60Days() throws Exception {
        String admin = signUpAdmin("holidays");
        LocalDate today = LocalDate.now(TodayParsers.PHNOM_PENH);
        LocalDate soon = today.plusDays(5);
        LocalDate later = today.plusDays(90);
        String soonItem = "{\"date\":\"" + soon + "\",\"nameEn\":\"Soon\",\"nameKm\":\"ឆាប់ៗ\"}";
        String laterItem = "{\"date\":\"" + later + "\",\"nameEn\":\"Later\"}";
        if (soon.getYear() == later.getYear()) {
            assertThat(put(admin, soon.getYear(), soonItem + "," + laterItem)).isEqualTo(200);
        } else {
            assertThat(put(admin, soon.getYear(), soonItem)).isEqualTo(200);
            assertThat(put(admin, later.getYear(), laterItem)).isEqualTo(200);
        }

        String body = body(call(null, HttpMethod.GET, "/today", null));

        assertThat((List<String>) JsonPath.read(body, "$.holidays[*].nameEn")).containsExactly("Soon");
        assertThat((String) JsonPath.read(body, "$.holidays[0].date")).isEqualTo(soon.toString());
        String wrongYear = "{\"year\":2027,\"holidays\":[{\"date\":\"2028-01-01\",\"nameEn\":\"Wrong\"}]}";
        assertThat(call(admin, HttpMethod.PUT, "/admin/today/holidays", wrongYear).getResponse().getStatus()).isEqualTo(400);
    }

    @Test
    void panelShowsStoredWeatherAirExchangeAndGold() throws Exception {
        todayRepository.saveValue("weather", "12", json.writeValueAsString(TodayParsers.parseMet(sample("met.json"), "x")),
                "MET Norway", "https://api.met.no", null);
        todayRepository.saveValue("air", "12", json.writeValueAsString(TodayParsers.parseOpenMeteoAir(sample("openmeteo-air.json"))),
                "Open-Meteo", "https://open-meteo.com", null);
        todayRepository.saveValue("exchange", null, json.writeValueAsString(new TodayParsers.ExchangeRates("2026-12-18",
                java.util.stream.Stream.concat(TodayParsers.parseFrankfurter(sample("frankfurter.json")).rates().stream(),
                        TodayParsers.crossRates(4073.0, sample("frankfurter-ecb.json"), List.of("THB", "EUR")).stream()).toList())),
                TodayFetcher.EXCHANGE_SOURCE, TodayFetcher.EXCHANGE_SOURCE_URL, null);
        todayRepository.saveValue("gold", null, "{\"usdPerOunce\":3656.649902}", "International reference", "https://gold-api.com", null);
        todayService.clearCache();

        String body = body(call(null, HttpMethod.GET, "/today?province=12", null));

        assertThat((Double) JsonPath.read(body, "$.weather.current.tempC")).isEqualTo(31.8);
        assertThat((String) JsonPath.read(body, "$.weather.attribution")).contains("MET Norway");
        assertThat((List<?>) JsonPath.read(body, "$.weather.hourly")).hasSize(12);
        assertThat((String) JsonPath.read(body, "$.weather.hourly[0].time")).endsWith("Z");
        assertThat((String) JsonPath.read(body, "$.weather.fetchedAt")).endsWith("Z");
        assertThat((Integer) JsonPath.read(body, "$.air.usAqi")).isEqualTo(48);
        assertThat((String) JsonPath.read(body, "$.air.level")).isEqualTo("good");
        assertThat((String) JsonPath.read(body, "$.exchange.source")).isEqualTo("NBC official rate (via Frankfurter)");
        assertThat(JsonPath.<List<Boolean>>read(body, "$.exchange.rates[?(@.currency == 'THB')].derived")).containsExactly(true);
        assertThat(JsonPath.<List<Boolean>>read(body, "$.exchange.rates[?(@.currency == 'USD')].derived")).containsExactly(false);
        double usd = JsonPath.<List<Number>>read(body, "$.exchange.rates[?(@.currency == 'USD')].khr").get(0).doubleValue();
        assertThat(((Number) JsonPath.read(body, "$.gold.usdPerChi")).doubleValue()).isCloseTo(440.85, org.assertj.core.data.Offset.offset(0.05));
        assertThat(((Number) JsonPath.read(body, "$.gold.khrPerChi")).doubleValue()).isCloseTo(440.85 * usd, org.assertj.core.data.Offset.offset(usd));
        assertThat((String) JsonPath.read(body, "$.updatedAt")).endsWith("Z");
        assertThat((Object) JsonPath.read(call(null, HttpMethod.GET, "/today?province=17", null).getResponse().getContentAsString(), "$.weather")).isNull();
    }

    @Test
    void exchangeOverrideWinsUntilRemoved() throws Exception {
        String admin = signUpAdmin("override");
        todayRepository.saveValue("exchange", null, json.writeValueAsString(new TodayParsers.ExchangeRates("2026-12-18",
                java.util.stream.Stream.concat(TodayParsers.parseFrankfurter(sample("frankfurter.json")).rates().stream(),
                        TodayParsers.crossRates(4073.0, sample("frankfurter-ecb.json"), List.of("THB", "EUR")).stream()).toList())),
                TodayFetcher.EXCHANGE_SOURCE, TodayFetcher.EXCHANGE_SOURCE_URL, null);

        assertThat(call(admin, HttpMethod.PUT, "/admin/today/exchange",
                "{\"rates\":[{\"currency\":\"usd\",\"khr\":4100}],\"note\":\"NBC page is down\"}").getResponse().getStatus()).isEqualTo(200);
        String during = body(call(null, HttpMethod.GET, "/today", null));
        assertThat(((Number) JsonPath.read(during, "$.exchange.rates[0].khr")).doubleValue()).isEqualTo(4100.0);
        assertThat((String) JsonPath.read(during, "$.exchange.source")).contains("NBC page is down");

        assertThat(call(admin, HttpMethod.DELETE, "/admin/today/exchange", null).getResponse().getStatus()).isEqualTo(204);
        assertThat((String) JsonPath.read(body(call(null, HttpMethod.GET, "/today", null)), "$.exchange.source")).isEqualTo("NBC official rate (via Frankfurter)");
    }

    @Test
    void exchangeFetcherUsesFrankfurterNbcAndDerivesCrossRates() throws Exception {
        when(http.get(contains("frankfurter.dev"), anyMap()))
                .thenAnswer(call -> new TodayHttp.Result(200, ((String) call.getArgument(0)).contains("providers=NBC")
                        ? sample("frankfurter.json") : sample("frankfurter-ecb.json"), Map.of()));

        assertThat(fetcher.fetchExchange()).isTrue();

        var stored = todayRepository.value("exchange", null).orElseThrow();
        assertThat(stored.source()).isEqualTo("NBC official rate (via Frankfurter)");
        String body = body(call(null, HttpMethod.GET, "/today", null));
        assertThat(JsonPath.<List<Number>>read(body, "$.exchange.rates[?(@.currency == 'USD')].khr").get(0).doubleValue()).isEqualTo(4073.0);
        assertThat(JsonPath.<List<Number>>read(body, "$.exchange.rates[?(@.currency == 'EUR')].khr").get(0).doubleValue()).isEqualTo(4349.17);
        assertThat(JsonPath.<List<Boolean>>read(body, "$.exchange.rates[?(@.currency == 'EUR')].derived")).containsExactly(true);
        assertThat((String) JsonPath.read(body, "$.exchange.date")).isEqualTo("2026-12-18");
    }

    @Test
    void exchangeFetcherKeepsUsdWhenCrossRatesFailAndTheLastGoodValueWhenNbcFails() throws Exception {
        when(http.get(contains("providers=NBC"), anyMap())).thenReturn(new TodayHttp.Result(200, sample("frankfurter.json"), Map.of()));
        when(http.get(contains("/v1/latest"), anyMap())).thenThrow(new IOException("offline"));
        assertThat(fetcher.fetchExchange()).isTrue();
        assertThat(JsonPath.<List<String>>read(body(call(null, HttpMethod.GET, "/today", null)), "$.exchange.rates[*].currency"))
                .containsExactly("USD");

        when(http.get(contains("providers=NBC"), anyMap())).thenReturn(new TodayHttp.Result(503, "down", Map.of()));
        assertThat(fetcher.fetchExchange()).isFalse();
        when(http.get(contains("providers=NBC"), anyMap())).thenThrow(new IOException("offline"));
        assertThat(fetcher.fetchExchange()).isFalse();

        assertThat(todayRepository.value("exchange", null).orElseThrow().payload()).contains("4073");
    }

    @Test
    void goldFetcherKeepsTheLastGoodValueWhenTheSourceFails() throws Exception {
        when(http.get(contains("gold-api"), anyMap())).thenReturn(new TodayHttp.Result(200, sample("gold.json"), Map.of()));
        assertThat(fetcher.fetchGold()).isTrue();

        when(http.get(contains("gold-api"), anyMap())).thenReturn(new TodayHttp.Result(500, "oops", Map.of()));
        assertThat(fetcher.fetchGold()).isFalse();

        assertThat(todayRepository.value("gold", null).orElseThrow().payload()).contains("3656.649902");
    }

    @Test
    void gdacsFetcherUpsertsWithoutDuplicates() throws Exception {
        String future = Instant.now().plus(5, ChronoUnit.DAYS).atOffset(ZoneOffset.UTC).toLocalDateTime().withNano(0).toString();
        String feed = sample("gdacs.json").replaceAll("\"todate\":\"[^\"]*\"", "\"todate\":\"" + future + "\"");
        when(http.get(contains("gdacs.org"), anyMap())).thenReturn(new TodayHttp.Result(200, feed, Map.of()));

        assertThat(fetcher.fetchAlerts()).isEqualTo(8);
        assertThat(fetcher.fetchAlerts()).isEqualTo(8);

        assertThat(jdbc.queryForObject("select count(*) from today_alerts where source_name = 'GDACS'", Integer.class)).isEqualTo(8);
        assertThat(jdbc.queryForObject("select count(distinct external_id) from today_alerts", Integer.class)).isEqualTo(8);
        assertThat((List<?>) JsonPath.read(body(call(null, HttpMethod.GET, "/today", null)), "$.alerts")).hasSize(8);

        when(http.get(contains("gdacs.org"), anyMap())).thenReturn(new TodayHttp.Result(204, "", Map.of()));
        assertThat(fetcher.fetchAlerts()).isZero();
    }

    private int put(String admin, int year, String items) throws Exception {
        return call(admin, HttpMethod.PUT, "/admin/today/holidays", "{\"year\":" + year + ",\"holidays\":[" + items + "]}")
                .getResponse().getStatus();
    }

    private String alert(String admin, String level, String title, List<String> provinces, Instant starts, Instant expires) throws Exception {
        String codes = provinces.stream().map(code -> "\"" + code + "\"").toList().toString();
        MvcResult result = call(admin, HttpMethod.POST, "/admin/today/alerts",
                "{\"level\":\"%s\",\"titleEn\":\"%s\",\"provinceCodes\":%s,\"sourceName\":\"MOWRAM\",\"startsAt\":\"%s\",\"expiresAt\":\"%s\"}"
                        .formatted(level, title, codes, starts, expires));
        assertThat(result.getResponse().getStatus()).as(body(result)).isEqualTo(201);
        return JsonPath.read(body(result), "$.id");
    }

    private String signUp(String prefix) throws Exception {
        return register("t" + prefix + run, "t" + prefix + run);
    }

    private String signUpAdmin(String prefix) throws Exception {
        return register("t" + prefix + run, "t" + prefix + run + ":admin");
    }

    private String register(String username, String token) throws Exception {
        String json = "{\"username\":\"%s\",\"displayName\":\"%s\",\"dateOfBirth\":\"1998-04-12\",\"termsAccepted\":true}"
                .formatted(username, username);
        assertThat(call(token, HttpMethod.POST, "/me/sync", json).getResponse().getStatus()).isEqualTo(200);
        users.add(token);
        return token;
    }

    private MvcResult call(String user, HttpMethod method, String path, String content) throws Exception {
        MockHttpServletRequestBuilder builder = request(method, API + path);
        if (user != null) {
            builder.header(HttpHeaders.AUTHORIZATION, "Bearer dev:" + user);
        }
        if (content != null) {
            builder.contentType(MediaType.APPLICATION_JSON).content(content);
        }
        return mockMvc.perform(builder).andReturn();
    }

    private static String body(MvcResult result) throws Exception {
        return result.getResponse().getContentAsString(StandardCharsets.UTF_8);
    }

    private static String sample(String name) throws IOException {
        try (var stream = TodayApiTest.class.getResourceAsStream("/today/" + name)) {
            return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        }
    }
}
