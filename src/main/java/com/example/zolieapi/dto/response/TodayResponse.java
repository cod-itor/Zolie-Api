package com.example.zolieapi.dto.response;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record TodayResponse(
        Province province,
        Instant updatedAt,
        Exchange exchange,
        Weather weather,
        Air air,
        Fuel fuel,
        Gold gold,
        List<Alert> alerts,
        List<Holiday> holidays
) {

    public record Province(String code, String nameEn, String nameKm) {
    }

    public record Rate(String currency, double khr, boolean derived) {
    }

    public record Exchange(String date, List<Rate> rates, String source, String sourceUrl) {
    }

    public record Current(Double tempC, String symbol, Double humidity, Double windKph, Double rainMm) {
    }

    public record Hour(String time, Double tempC, String symbol, Double rainMm, int rainChance) {
    }

    public record Day(String date, Double minC, Double maxC, String symbol, int rainChance) {
    }

    public record Weather(Current current, List<Hour> hourly, List<Day> daily, String source, String attribution,
                          Instant fetchedAt) {
    }

    public record Air(Double pm25, Integer usAqi, String level, String source, Instant fetchedAt) {
    }

    public record Fuel(Long petrolKhr, Long dieselKhr, String effectiveFrom, String source, String sourceUrl) {
    }

    public record Gold(Double usdPerOunce, Double usdPerChi, Double usdPerDamlung, Double khrPerChi, String source,
                       Instant fetchedAt) {
    }

    public record Alert(UUID id, String level, String titleEn, String titleKm, String bodyEn, String bodyKm,
                        List<String> provinceCodes, String sourceName, String sourceUrl, Instant startsAt,
                        Instant expiresAt) {
    }

    public record Holiday(String date, String nameEn, String nameKm) {
    }
}
