package com.example.zolieapi.today;

import com.example.zolieapi.dto.response.TodayProvinceResponse;
import com.example.zolieapi.dto.response.TodayResponse;
import com.example.zolieapi.dto.response.TodayResponse.Air;
import com.example.zolieapi.dto.response.TodayResponse.Exchange;
import com.example.zolieapi.dto.response.TodayResponse.Fuel;
import com.example.zolieapi.dto.response.TodayResponse.Gold;
import com.example.zolieapi.dto.response.TodayResponse.Province;
import com.example.zolieapi.dto.response.TodayResponse.Rate;
import com.example.zolieapi.dto.response.TodayResponse.Weather;
import com.example.zolieapi.exception.ApiException;
import com.example.zolieapi.repository.UserRepository;
import com.example.zolieapi.today.TodayParsers.AirData;
import com.example.zolieapi.today.TodayParsers.WeatherData;
import com.example.zolieapi.today.TodayRepository.StoredValue;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import tools.jackson.databind.json.JsonMapper;

@Service
@RequiredArgsConstructor
public class TodayService {

    public static final String DEFAULT_PROVINCE = "12";

    private static final Duration CACHE_TTL = Duration.ofSeconds(60);
    private static final int HOLIDAY_DAYS = 60;
    private static final double GRAMS_PER_OUNCE = 31.1035;
    private static final double GRAMS_PER_DAMLUNG = 37.5;

    private final TodayRepository repository;
    private final UserRepository userRepository;
    private final JsonMapper jsonMapper = JsonMapper.builder().build();
    private final Map<String, Cached> cache = new ConcurrentHashMap<>();

    private record Cached(TodayResponse response, Instant expiresAt) {
    }

    public List<TodayProvinceResponse> provinces() {
        return repository.provinces();
    }

    public void clearCache() {
        cache.clear();
    }

    public TodayResponse get(UUID userId, String requestedProvince) {
        TodayProvinceResponse province = resolve(userId, requestedProvince);
        Cached cached = cache.get(province.code());
        if (cached != null && cached.expiresAt().isAfter(Instant.now())) {
            return cached.response();
        }
        TodayResponse response = assemble(province);
        cache.put(province.code(), new Cached(response, Instant.now().plus(CACHE_TTL)));
        return response;
    }

    private TodayProvinceResponse resolve(UUID userId, String requested) {
        if (requested != null && !requested.isBlank()) {
            return repository.province(requested.trim()).orElseThrow(() -> ApiException.invalid("Unknown province code."));
        }
        Optional<TodayProvinceResponse> fromCity = userId == null
                ? Optional.empty()
                : userRepository.findById(userId)
                        .map(user -> user.getCity())
                        .filter(city -> city != null && !city.isBlank())
                        .flatMap(city -> repository.provinceByName(normalize(city)));
        return fromCity.or(() -> repository.province(DEFAULT_PROVINCE)).orElseThrow(ApiException::notFound);
    }

    private TodayResponse assemble(TodayProvinceResponse province) {
        Instant now = Instant.now();
        LocalDate today = LocalDate.now(TodayParsers.PHNOM_PENH);
        Instant[] latest = {null};

        Optional<StoredValue> override = repository.value("exchange_override", null)
                .filter(value -> value.validUntil() != null && value.validUntil().isAfter(now));
        Optional<StoredValue> exchangeRow = override.isPresent() ? override : repository.value("exchange", null);
        Exchange exchange = exchangeRow.map(value -> {
            touch(latest, value.fetchedAt());
            TodayParsers.ExchangeRates rates = jsonMapper.readValue(value.payload(), TodayParsers.ExchangeRates.class);
            return new Exchange(rates.date(), rates.rates(), value.source(), value.sourceUrl());
        }).orElse(null);

        Weather weather = repository.value("weather", province.code()).map(value -> {
            touch(latest, value.fetchedAt());
            WeatherData data = jsonMapper.readValue(value.payload(), WeatherData.class);
            return new Weather(data.current(), data.hourly(), data.daily(), "MET Norway",
                    "Weather data from MET Norway", value.fetchedAt());
        }).orElse(null);

        Air air = repository.value("air", province.code()).map(value -> {
            touch(latest, value.fetchedAt());
            AirData data = jsonMapper.readValue(value.payload(), AirData.class);
            return new Air(data.pm25(), data.usAqi(), data.level(), value.source(), value.fetchedAt());
        }).orElse(null);

        Fuel fuel = repository.value("fuel", null).map(value -> {
            touch(latest, value.fetchedAt());
            Map<?, ?> data = jsonMapper.readValue(value.payload(), Map.class);
            return new Fuel(((Number) data.get("petrolKhr")).longValue(), ((Number) data.get("dieselKhr")).longValue(),
                    String.valueOf(data.get("effectiveFrom")), value.source(), value.sourceUrl());
        }).orElse(null);

        Double usdKhr = exchange == null ? null : exchange.rates().stream()
                .filter(rate -> "USD".equals(rate.currency())).map(Rate::khr).findFirst().orElse(null);
        Gold gold = repository.value("gold", null).map(value -> {
            touch(latest, value.fetchedAt());
            double ounce = ((Number) jsonMapper.readValue(value.payload(), Map.class).get("usdPerOunce")).doubleValue();
            double chi = TodayParsers.usdPerChi(ounce);
            return new Gold(round2(ounce), round2(chi), round2(ounce * GRAMS_PER_DAMLUNG / GRAMS_PER_OUNCE),
                    usdKhr == null ? null : Double.valueOf(Math.round(chi * usdKhr)), value.source(), value.fetchedAt());
        }).orElse(null);

        return new TodayResponse(new Province(province.code(), province.nameEn(), province.nameKm()),
                latest[0] == null ? now : latest[0], exchange, weather, air, fuel, gold,
                repository.activeAlerts(province.code(), now), repository.holidays(today, today.plusDays(HOLIDAY_DAYS)));
    }

    private static void touch(Instant[] latest, Instant candidate) {
        if (candidate != null && (latest[0] == null || candidate.isAfter(latest[0]))) {
            latest[0] = candidate;
        }
    }

    private static String normalize(String city) {
        return city.trim().replaceAll("\\s+", " ");
    }

    private static double round2(double value) {
        return Math.round(value * 100) / 100.0;
    }
}
