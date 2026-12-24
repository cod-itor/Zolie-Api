package com.example.zolieapi.today;

import com.example.zolieapi.dto.response.TodayProvinceResponse;
import com.example.zolieapi.dto.response.TodayResponse.Alert;
import com.example.zolieapi.dto.response.TodayResponse.Rate;
import com.example.zolieapi.today.TodayParsers.AirData;
import com.example.zolieapi.today.TodayParsers.GdacsEvent;
import com.example.zolieapi.today.TodayParsers.ExchangeRates;
import com.example.zolieapi.today.TodayParsers.WeatherData;
import java.io.IOException;
import java.time.Duration;
import java.time.Instant;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

@Slf4j
@Component
@RequiredArgsConstructor
public class TodayFetcher {

    public static final String EXCHANGE_SOURCE = "NBC official rate (via Frankfurter)";
    public static final String EXCHANGE_SOURCE_URL = "https://frankfurter.dev";
    public static final String NBC_USD_URL = "https://api.frankfurter.dev/v2/rates?base=USD&quotes=KHR&providers=NBC";
    public static final String ECB_USD_URL = "https://api.frankfurter.dev/v1/latest?base=USD&symbols=%s";
    public static final String MET_URL = "https://api.met.no/weatherapi/locationforecast/2.0/compact?lat=%s&lon=%s";
    public static final String AIR_URL = "https://air-quality-api.open-meteo.com/v1/air-quality?latitude=%s&longitude=%s&current=pm2_5,us_aqi";
    public static final String GOLD_URL = "https://api.gold-api.com/price/XAU";
    public static final String GDACS_URL = "https://www.gdacs.org/gdacsapi/api/events/geteventlist/SEARCH"
            + "?eventlist=FL;TC;EQ;DR;VO;WF&alertlevel=Green;Orange;Red&country=Cambodia&fromdate=%s&todate=%s";

    private static final List<String> CROSS_CURRENCIES = List.of("THB", "EUR", "CNY", "JPY", "GBP", "AUD", "SGD");
    private static final Duration WEATHER_MIN_VALIDITY = Duration.ofMinutes(20);
    private static final Duration AIR_VALIDITY = Duration.ofMinutes(50);
    private static final Duration GOLD_VALIDITY = Duration.ofMinutes(50);
    private static final long PROVINCE_PAUSE_MS = 200;

    private final TodayHttp http;
    private final TodayRepository repository;
    private final TodayService todayService;
    private final JsonMapper jsonMapper = JsonMapper.builder().build();

    public boolean fetchExchange() {
        try {
            TodayHttp.Result official = http.get(NBC_USD_URL, Map.of());
            if (official.status() != 200) {
                throw new IOException("Frankfurter answered " + official.status());
            }
            ExchangeRates usd = TodayParsers.parseFrankfurter(official.body());
            List<Rate> rates = new ArrayList<>(usd.rates());
            try {
                TodayHttp.Result ecb = http.get(ECB_USD_URL.formatted(String.join(",", CROSS_CURRENCIES)), Map.of());
                if (ecb.status() == 200) {
                    rates.addAll(TodayParsers.crossRates(usd.rates().get(0).khr(), ecb.body(), CROSS_CURRENCIES));
                }
            } catch (IOException | RuntimeException e) {
                log.warn("Cross rates failed, keeping USD only: {}", e.getMessage());
            }
            store("exchange", new ExchangeRates(usd.date(), rates), EXCHANGE_SOURCE, EXCHANGE_SOURCE_URL);
            return true;
        } catch (IOException | RuntimeException e) {
            log.warn("Exchange rates failed, keeping the last good value: {}", e.getMessage());
            return false;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        }
    }

    public int fetchWeather() {
        int updated = 0;
        for (TodayProvinceResponse province : repository.provinces()) {
            try {
                if (fetchWeather(province)) {
                    updated++;
                }
                Thread.sleep(PROVINCE_PAUSE_MS);
            } catch (IOException | RuntimeException e) {
                log.warn("Weather failed for province {}: {}", province.code(), e.getMessage());
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                break;
            }
        }
        todayService.clearCache();
        return updated;
    }

    boolean fetchWeather(TodayProvinceResponse province) throws IOException, InterruptedException {
        Optional<TodayRepository.StoredValue> stored = repository.value("weather", province.code());
        if (stored.isPresent() && stored.get().validUntil() != null && stored.get().validUntil().isAfter(Instant.now())) {
            return false;
        }
        Map<String, String> headers = new java.util.HashMap<>();
        stored.ifPresent(value -> {
            String lastModified = jsonMapper.readTree(value.payload()).path("lastModified").asString(null);
            if (lastModified != null) {
                headers.put("If-Modified-Since", lastModified);
            }
        });
        TodayHttp.Result result = http.get(MET_URL.formatted(coordinate(province.lat()), coordinate(province.lon())), headers);
        Instant validUntil = expires(result.header("expires"), WEATHER_MIN_VALIDITY);
        if (result.status() == 304 && stored.isPresent()) {
            repository.extendValue("weather", province.code(), validUntil);
            return false;
        }
        if (result.status() != 200) {
            throw new IOException("MET answered " + result.status());
        }
        WeatherData data = TodayParsers.parseMet(result.body(), result.header("last-modified"));
        repository.saveValue("weather", province.code(), jsonMapper.writeValueAsString(data), "MET Norway",
                "https://api.met.no", validUntil);
        return true;
    }

    // Open-Meteo's free tier is for non-commercial use; a paid plan is needed if Zolie becomes commercial.
    public int fetchAir() {
        int updated = 0;
        for (TodayProvinceResponse province : repository.provinces()) {
            try {
                TodayHttp.Result result = http.get(AIR_URL.formatted(coordinate(province.lat()), coordinate(province.lon())),
                        Map.of());
                if (result.status() != 200) {
                    throw new IOException("Open-Meteo answered " + result.status());
                }
                AirData data = TodayParsers.parseOpenMeteoAir(result.body());
                repository.saveValue("air", province.code(), jsonMapper.writeValueAsString(data), "Open-Meteo",
                        "https://open-meteo.com", Instant.now().plus(AIR_VALIDITY));
                updated++;
                Thread.sleep(PROVINCE_PAUSE_MS);
            } catch (IOException | RuntimeException e) {
                log.warn("Air quality failed for province {}: {}", province.code(), e.getMessage());
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                break;
            }
        }
        todayService.clearCache();
        return updated;
    }

    public boolean fetchGold() {
        try {
            TodayHttp.Result result = http.get(GOLD_URL, Map.of());
            if (result.status() != 200) {
                throw new IOException("Gold API answered " + result.status());
            }
            double ounce = TodayParsers.parseGoldUsdPerOunce(result.body());
            repository.saveValue("gold", null, jsonMapper.writeValueAsString(Map.of("usdPerOunce", ounce)),
                    "International reference (gold-api.com)", "https://gold-api.com", Instant.now().plus(GOLD_VALIDITY));
            todayService.clearCache();
            return true;
        } catch (IOException | RuntimeException e) {
            log.warn("Gold price failed: {}", e.getMessage());
            return false;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        }
    }

    public int fetchAlerts() {
        try {
            Instant now = Instant.now();
            TodayHttp.Result result = http.get(GDACS_URL.formatted(now.minus(Duration.ofDays(30)).toString().substring(0, 10),
                    now.plus(Duration.ofDays(1)).toString().substring(0, 10)), Map.of());
            if (result.status() != 200 && result.status() != 204) {
                throw new IOException("GDACS answered " + result.status());
            }
            int saved = 0;
            for (GdacsEvent event : TodayParsers.parseGdacs(result.status() == 204 ? "" : result.body())) {
                Instant expires = (event.endsAt() == null ? now : event.endsAt()).plus(Duration.ofDays(1));
                if (!expires.isAfter(now)) {
                    continue;
                }
                Instant starts = event.startsAt() == null ? now : event.startsAt();
                repository.upsertExternalAlert(event.externalId(), new Alert(null, event.level(), event.title(), null,
                        event.body(), null, List.of(), "GDACS", event.url(), starts, expires));
                saved++;
            }
            todayService.clearCache();
            return saved;
        } catch (IOException | RuntimeException e) {
            log.warn("GDACS alerts failed: {}", e.getMessage());
            return 0;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return 0;
        }
    }

    public boolean hasExchange() {
        return repository.value("exchange", null).isPresent();
    }

    private void store(String key, ExchangeRates rates, String source, String sourceUrl) {
        repository.saveValue(key, null, jsonMapper.writeValueAsString(rates), source, sourceUrl, null);
        todayService.clearCache();
    }

    private static Instant expires(String header, Duration minimum) {
        Instant floor = Instant.now().plus(minimum);
        if (header == null) {
            return floor;
        }
        try {
            Instant parsed = ZonedDateTime.parse(header, DateTimeFormatter.RFC_1123_DATE_TIME).toInstant();
            return parsed.isAfter(floor) ? parsed : floor;
        } catch (RuntimeException e) {
            return floor;
        }
    }

    private static String coordinate(double value) {
        return String.format(Locale.ROOT, "%.4f", value);
    }
}
