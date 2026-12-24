package com.example.zolieapi.today;

import com.example.zolieapi.dto.response.TodayResponse.Current;
import com.example.zolieapi.dto.response.TodayResponse.Day;
import com.example.zolieapi.dto.response.TodayResponse.Hour;
import com.example.zolieapi.dto.response.TodayResponse.Rate;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

public final class TodayParsers {

    public static final ZoneId PHNOM_PENH = ZoneId.of("Asia/Phnom_Penh");

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final int HOURLY_COUNT = 12;
    private static final int DAILY_COUNT = 7;
    private static final double MS_TO_KPH = 3.6;
    private static final double GRAMS_PER_OUNCE = 31.1035;
    private static final double GRAMS_PER_CHI = 3.75;

    private TodayParsers() {
    }

    public record ExchangeRates(String date, List<Rate> rates) {
    }

    public record WeatherData(Current current, List<Hour> hourly, List<Day> daily, String lastModified) {
    }

    public record AirData(Double pm25, Integer usAqi, String level) {
    }

    public record GdacsEvent(String externalId, String level, String title, String body, String url, Instant startsAt,
                             Instant endsAt) {
    }

    public static ExchangeRates parseFrankfurter(String json) {
        JsonNode root = JSON.readTree(json);
        List<Rate> rates = new ArrayList<>();
        String date = null;
        for (JsonNode item : root) {
            if ("KHR".equals(item.path("quote").asString("")) && item.path("rate").isNumber()) {
                rates.add(new Rate(item.path("base").asString(), item.path("rate").asDouble(), false));
                date = item.path("date").asString(date);
            }
        }
        if (rates.isEmpty()) {
            throw new IllegalArgumentException("Frankfurter returned no KHR rates");
        }
        return new ExchangeRates(date, rates);
    }

    public static List<Rate> crossRates(double usdKhr, String ecbJson, List<String> currencies) {
        JsonNode rates = JSON.readTree(ecbJson).path("rates");
        List<Rate> result = new ArrayList<>();
        for (String currency : currencies) {
            JsonNode perUsd = rates.path(currency);
            if (perUsd.isNumber() && perUsd.asDouble() > 0) {
                result.add(new Rate(currency, round2(usdKhr / perUsd.asDouble()), true));
            }
        }
        return result;
    }

    public static WeatherData parseMet(String json, String lastModified) {
        JsonNode series = JSON.readTree(json).path("properties").path("timeseries");
        if (!series.isArray() || series.isEmpty()) {
            throw new IllegalArgumentException("MET response has no timeseries");
        }
        JsonNode first = series.get(0);
        JsonNode details = first.path("data").path("instant").path("details");
        Current current = new Current(
                number(details, "air_temperature"),
                symbol(first.path("data"), "next_1_hours", "next_6_hours", "next_12_hours"),
                number(details, "relative_humidity"),
                details.path("wind_speed").isNumber() ? round1(details.path("wind_speed").asDouble() * MS_TO_KPH) : null,
                precipitation(first.path("data")));

        List<Hour> hourly = new ArrayList<>();
        for (int i = 0; i < Math.min(HOURLY_COUNT, series.size()); i++) {
            JsonNode entry = series.get(i);
            double rain = precipitation(entry.path("data")) == null ? 0 : precipitation(entry.path("data"));
            hourly.add(new Hour(entry.path("time").asString(),
                    number(entry.path("data").path("instant").path("details"), "air_temperature"),
                    symbol(entry.path("data"), "next_1_hours", "next_6_hours", "next_12_hours"),
                    rain, rainChance(entry.path("data"), rain)));
        }

        Map<LocalDate, DayAcc> days = new LinkedHashMap<>();
        for (JsonNode entry : series) {
            Instant time = Instant.parse(entry.path("time").asString());
            LocalDate date = time.atZone(PHNOM_PENH).toLocalDate();
            DayAcc day = days.computeIfAbsent(date, key -> new DayAcc());
            Double temp = number(entry.path("data").path("instant").path("details"), "air_temperature");
            if (temp != null) {
                day.min = day.min == null ? temp : Math.min(day.min, temp);
                day.max = day.max == null ? temp : Math.max(day.max, temp);
            }
            JsonNode data = entry.path("data");
            if (data.has("next_1_hours")) {
                day.rain += data.path("next_1_hours").path("details").path("precipitation_amount").asDouble(0);
            } else if (data.has("next_6_hours") && time.atZone(ZoneOffset.UTC).getHour() % 6 == 0) {
                day.rain += data.path("next_6_hours").path("details").path("precipitation_amount").asDouble(0);
            }
            if (data.path("next_6_hours").path("details").path("probability_of_precipitation").isNumber()) {
                day.probability = Math.max(day.probability,
                        (int) Math.round(data.path("next_6_hours").path("details").path("probability_of_precipitation").asDouble()));
            }
            String sym = symbol(data, "next_12_hours", "next_6_hours", "next_1_hours");
            if (sym != null) {
                int distance = Math.abs(time.atZone(PHNOM_PENH).getHour() - 12);
                if (day.symbol == null || distance < day.symbolDistance) {
                    day.symbol = sym;
                    day.symbolDistance = distance;
                }
            }
        }
        List<Day> daily = new ArrayList<>();
        for (Map.Entry<LocalDate, DayAcc> entry : days.entrySet()) {
            if (daily.size() == DAILY_COUNT) {
                break;
            }
            DayAcc day = entry.getValue();
            int chance = day.probability > 0 ? day.probability : chanceFromMillimetres(day.rain, true);
            daily.add(new Day(entry.getKey().toString(), day.min == null ? null : round1(day.min),
                    day.max == null ? null : round1(day.max), day.symbol, chance));
        }
        return new WeatherData(current, hourly, daily, lastModified);
    }

    public static AirData parseOpenMeteoAir(String json) {
        JsonNode current = JSON.readTree(json).path("current");
        Double pm25 = number(current, "pm2_5");
        Integer aqi = current.path("us_aqi").isNumber() ? (int) Math.round(current.path("us_aqi").asDouble()) : null;
        if (pm25 == null && aqi == null) {
            throw new IllegalArgumentException("Open-Meteo returned no air-quality values");
        }
        return new AirData(pm25, aqi, aqi == null ? null : aqiLevel(aqi));
    }

    public static double parseGoldUsdPerOunce(String json) {
        JsonNode price = JSON.readTree(json).path("price");
        if (!price.isNumber() || price.asDouble() <= 0) {
            throw new IllegalArgumentException("Gold response has no price");
        }
        return price.asDouble();
    }

    public static double usdPerChi(double usdPerOunce) {
        return usdPerOunce * GRAMS_PER_CHI / GRAMS_PER_OUNCE;
    }

    public static List<GdacsEvent> parseGdacs(String json) {
        List<GdacsEvent> events = new ArrayList<>();
        if (json == null || json.isBlank()) {
            return events;
        }
        for (JsonNode feature : JSON.readTree(json).path("features")) {
            JsonNode p = feature.path("properties");
            if (!"KHM".equals(p.path("iso3").asString(""))) {
                continue;
            }
            String level = switch (p.path("alertlevel").asString("").toLowerCase(Locale.ROOT)) {
                case "red" -> "emergency";
                case "orange" -> "warning";
                default -> "info";
            };
            String name = p.path("name").asString("Disaster alert");
            events.add(new GdacsEvent(
                    "gdacs:" + p.path("eventtype").asString() + ":" + p.path("eventid").asString(),
                    level,
                    name + " (GDACS " + p.path("alertlevel").asString("Green") + ")",
                    p.path("htmldescription").asString(name),
                    p.path("url").path("report").asString(null),
                    gdacsTime(p.path("fromdate").asString(null)),
                    gdacsTime(p.path("todate").asString(null))));
        }
        return events;
    }

    public static String aqiLevel(int aqi) {
        if (aqi <= 50) {
            return "good";
        }
        if (aqi <= 100) {
            return "moderate";
        }
        if (aqi <= 150) {
            return "unhealthy_sensitive";
        }
        if (aqi <= 200) {
            return "unhealthy";
        }
        if (aqi <= 300) {
            return "very_unhealthy";
        }
        return "hazardous";
    }

    /** MET's compact feed has no probability, so a simple chance is derived from the forecast rain amount. */
    static int chanceFromMillimetres(double mm, boolean wholeDay) {
        double scaled = wholeDay ? mm : mm * 4;
        if (scaled >= 10) {
            return 90;
        }
        if (scaled >= 5) {
            return 80;
        }
        if (scaled >= 2) {
            return 65;
        }
        if (scaled >= 0.5) {
            return 45;
        }
        return scaled > 0.1 ? 25 : 5;
    }

    private static int rainChance(JsonNode data, double hourRain) {
        JsonNode probability = data.path("next_6_hours").path("details").path("probability_of_precipitation");
        return probability.isNumber() ? (int) Math.round(probability.asDouble()) : chanceFromMillimetres(hourRain, false);
    }

    private static Double precipitation(JsonNode data) {
        for (String span : List.of("next_1_hours", "next_6_hours")) {
            JsonNode amount = data.path(span).path("details").path("precipitation_amount");
            if (amount.isNumber()) {
                return "next_6_hours".equals(span) ? round1(amount.asDouble() / 6) : amount.asDouble();
            }
        }
        return null;
    }

    private static String symbol(JsonNode data, String... spans) {
        for (String span : spans) {
            JsonNode code = data.path(span).path("summary").path("symbol_code");
            if (code.isString()) {
                return code.asString();
            }
        }
        return null;
    }

    private static Double number(JsonNode node, String field) {
        return node.path(field).isNumber() ? node.path(field).asDouble() : null;
    }

    private static Instant gdacsTime(String value) {
        return value == null || value.isBlank() ? null : java.time.LocalDateTime.parse(value).toInstant(ZoneOffset.UTC);
    }

    private static double round1(double value) {
        return Math.round(value * 10) / 10.0;
    }

    private static double round2(double value) {
        return Math.round(value * 100) / 100.0;
    }

    private static final class DayAcc {

        Double min;
        Double max;
        double rain;
        int probability;
        String symbol;
        int symbolDistance;
    }
}
