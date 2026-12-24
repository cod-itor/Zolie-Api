package com.example.zolieapi.today;

import com.example.zolieapi.dto.request.TodayAlertPatchRequest;
import com.example.zolieapi.dto.request.TodayAlertRequest;
import com.example.zolieapi.dto.request.TodayExchangeOverrideRequest;
import com.example.zolieapi.dto.request.TodayFuelRequest;
import com.example.zolieapi.dto.request.TodayHolidaysRequest;
import com.example.zolieapi.dto.response.TodayResponse.Alert;
import com.example.zolieapi.dto.response.TodayResponse.Exchange;
import com.example.zolieapi.dto.response.TodayResponse.Fuel;
import com.example.zolieapi.dto.response.TodayResponse.Holiday;
import com.example.zolieapi.dto.response.TodayResponse.Rate;
import com.example.zolieapi.exception.ApiException;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import tools.jackson.databind.json.JsonMapper;

@Service
@RequiredArgsConstructor
public class TodayAdminService {

    private static final Set<String> LEVELS = Set.of("info", "watch", "warning", "emergency");
    private static final String FUEL_SOURCE = "Ministry of Commerce";
    private static final int DEFAULT_OVERRIDE_HOURS = 24;

    private final TodayRepository repository;
    private final TodayService todayService;
    private final JsonMapper jsonMapper = JsonMapper.builder().build();

    public Alert createAlert(UUID adminId, TodayAlertRequest request) {
        Instant starts = request.startsAt() == null ? Instant.now() : request.startsAt();
        Alert alert = new Alert(null, level(request.level()), request.titleEn(), request.titleKm(), request.bodyEn(),
                request.bodyKm(), provinces(request.provinceCodes()), request.sourceName(), request.sourceUrl(), starts,
                request.expiresAt());
        requireOrder(alert);
        UUID id = repository.insertAlert(alert, adminId);
        todayService.clearCache();
        return repository.alert(id).orElseThrow(ApiException::notFound);
    }

    public Alert updateAlert(UUID id, TodayAlertPatchRequest patch) {
        Alert current = repository.alert(id).orElseThrow(ApiException::notFound);
        Alert merged = new Alert(id,
                patch.level() == null ? current.level() : level(patch.level()),
                patch.titleEn() == null ? current.titleEn() : patch.titleEn(),
                patch.titleKm() == null ? current.titleKm() : patch.titleKm(),
                patch.bodyEn() == null ? current.bodyEn() : patch.bodyEn(),
                patch.bodyKm() == null ? current.bodyKm() : patch.bodyKm(),
                patch.provinceCodes() == null ? current.provinceCodes() : provinces(patch.provinceCodes()),
                patch.sourceName() == null ? current.sourceName() : patch.sourceName(),
                patch.sourceUrl() == null ? current.sourceUrl() : patch.sourceUrl(),
                patch.startsAt() == null ? current.startsAt() : patch.startsAt(),
                patch.expiresAt() == null ? current.expiresAt() : patch.expiresAt());
        requireOrder(merged);
        repository.updateAlert(merged);
        todayService.clearCache();
        return repository.alert(id).orElseThrow(ApiException::notFound);
    }

    public void deleteAlert(UUID id) {
        if (!repository.deleteAlert(id)) {
            throw ApiException.notFound();
        }
        todayService.clearCache();
    }

    public Fuel putFuel(TodayFuelRequest request) {
        repository.saveValue("fuel", null, jsonMapper.writeValueAsString(Map.of("petrolKhr", request.petrolKhr(),
                "dieselKhr", request.dieselKhr(), "effectiveFrom", request.effectiveFrom().toString())),
                FUEL_SOURCE, request.sourceUrl(), null);
        todayService.clearCache();
        return new Fuel(request.petrolKhr(), request.dieselKhr(), request.effectiveFrom().toString(), FUEL_SOURCE,
                request.sourceUrl());
    }

    public List<Holiday> putHolidays(TodayHolidaysRequest request) {
        List<Holiday> holidays = request.holidays().stream().map(item -> {
            if (item.date().getYear() != request.year()) {
                throw ApiException.invalid("Every holiday date must be in " + request.year() + ".");
            }
            return new Holiday(item.date().toString(), item.nameEn(), item.nameKm());
        }).toList();
        repository.replaceHolidays(request.year(), holidays);
        todayService.clearCache();
        return repository.holidays(LocalDate.of(request.year(), 1, 1), LocalDate.of(request.year(), 12, 31));
    }

    public Exchange putExchangeOverride(TodayExchangeOverrideRequest request) {
        List<Rate> rates = request.rates().stream()
                .map(rate -> new Rate(rate.currency().toUpperCase(Locale.ROOT), rate.khr(), false)).toList();
        String date = LocalDate.now(TodayParsers.PHNOM_PENH).toString();
        int hours = request.validHours() == null ? DEFAULT_OVERRIDE_HOURS : request.validHours();
        String source = request.note() == null || request.note().isBlank()
                ? "Zolie team (manual)"
                : "Zolie team (manual): " + request.note().trim();
        repository.saveValue("exchange_override", null, jsonMapper.writeValueAsString(new TodayParsers.ExchangeRates(date, rates)),
                source, null, Instant.now().plus(Duration.ofHours(hours)));
        todayService.clearCache();
        return new Exchange(date, rates, source, null);
    }

    public void deleteExchangeOverride() {
        repository.deleteValue("exchange_override");
        todayService.clearCache();
    }

    private String level(String value) {
        String level = value.trim().toLowerCase(Locale.ROOT);
        if (!LEVELS.contains(level)) {
            throw ApiException.invalid("level must be info, watch, warning or emergency");
        }
        return level;
    }

    private List<String> provinces(List<String> codes) {
        if (codes == null) {
            return List.of();
        }
        for (String code : codes) {
            if (repository.province(code).isEmpty()) {
                throw ApiException.invalid("Unknown province code " + code);
            }
        }
        return List.copyOf(codes);
    }

    private static void requireOrder(Alert alert) {
        if (!alert.expiresAt().isAfter(alert.startsAt())) {
            throw ApiException.invalid("expiresAt must be after startsAt");
        }
    }
}
