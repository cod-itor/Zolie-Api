package com.example.zolieapi;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.example.zolieapi.dto.response.TodayResponse.Rate;
import com.example.zolieapi.today.TodayParsers;
import com.example.zolieapi.today.TodayParsers.AirData;
import com.example.zolieapi.today.TodayParsers.GdacsEvent;
import com.example.zolieapi.today.TodayParsers.ExchangeRates;
import com.example.zolieapi.today.TodayParsers.WeatherData;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.jupiter.api.Test;

class TodayParsersTest {

    @Test
    void frankfurterGivesTheOfficialNbcUsdRate() throws Exception {
        ExchangeRates rates = TodayParsers.parseFrankfurter(sample("frankfurter.json"));

        assertThat(rates.date()).isEqualTo("2026-12-18");
        assertThat(rates.rates()).containsExactly(new Rate("USD", 4073.0, false));
        assertThatThrownBy(() -> TodayParsers.parseFrankfurter("[]")).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void crossRatesAreUsdKhrDividedByUsdToCurrencyAndRoundedToTwoDecimals() throws Exception {
        List<Rate> rates = TodayParsers.crossRates(4073.0, sample("frankfurter-ecb.json"),
                List.of("THB", "EUR", "CNY", "JPY", "GBP", "AUD", "SGD", "XXX"));

        assertThat(rates).extracting(Rate::currency).containsExactly("THB", "EUR", "CNY", "JPY", "GBP", "AUD", "SGD");
        assertThat(rates).allSatisfy(rate -> assertThat(rate.derived()).isTrue());
        assertThat(rate(rates, "THB")).isEqualTo(119.65);
        assertThat(rate(rates, "EUR")).isEqualTo(4349.17);
        assertThat(rate(rates, "JPY")).isEqualTo(25.18);
        assertThat(rate(rates, "CNY")).isEqualTo(607.64);
        assertThat(TodayParsers.crossRates(4073.0, "{\"rates\":{}}", List.of("THB"))).isEmpty();
    }

    @Test
    void metForecastGivesCurrentHourlyAndDaily() throws Exception {
        WeatherData data = TodayParsers.parseMet(sample("met.json"), "Thu, 24 Dec 2026 08:44:39 GMT");

        assertThat(data.current().tempC()).isEqualTo(31.8);
        assertThat(data.current().humidity()).isEqualTo(55.2);
        assertThat(data.current().windKph()).isEqualTo(15.8);
        assertThat(data.current().symbol()).isEqualTo("cloudy");
        assertThat(data.current().rainMm()).isZero();
        assertThat(data.hourly()).hasSize(12);
        assertThat(data.hourly().get(0).time()).endsWith("Z");
        assertThat(data.hourly()).allSatisfy(hour -> assertThat(hour.rainChance()).isBetween(0, 100));
        assertThat(data.daily()).hasSizeBetween(3, 7);
        assertThat(data.daily().get(0).date()).matches("\\d{4}-\\d{2}-\\d{2}");
        assertThat(data.daily()).allSatisfy(day -> {
            assertThat(day.minC()).isLessThanOrEqualTo(day.maxC());
            assertThat(day.symbol()).isNotBlank();
        });
        assertThat(data.lastModified()).isEqualTo("Thu, 24 Dec 2026 08:44:39 GMT");
    }

    @Test
    void metWithoutDataIsRejected() {
        assertThatThrownBy(() -> TodayParsers.parseMet("{\"properties\":{}}", null)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void openMeteoGivesPm25AndAqiLevel() throws Exception {
        AirData air = TodayParsers.parseOpenMeteoAir(sample("openmeteo-air.json"));

        assertThat(air.pm25()).isEqualTo(5.9);
        assertThat(air.usAqi()).isEqualTo(48);
        assertThat(air.level()).isEqualTo("good");
    }

    @Test
    void aqiLevelsFollowTheUsBands() {
        assertThat(List.of(0, 50, 51, 100, 101, 150, 151, 200, 201, 300, 301).stream().map(TodayParsers::aqiLevel).toList())
                .containsExactly("good", "good", "moderate", "moderate", "unhealthy_sensitive", "unhealthy_sensitive",
                        "unhealthy", "unhealthy", "very_unhealthy", "very_unhealthy", "hazardous");
    }

    @Test
    void goldPriceIsConvertedToChi() throws Exception {
        double ounce = TodayParsers.parseGoldUsdPerOunce(sample("gold.json"));

        assertThat(ounce).isEqualTo(3656.649902);
        assertThat(TodayParsers.usdPerChi(ounce)).isCloseTo(440.85, org.assertj.core.data.Offset.offset(0.05));
        assertThatThrownBy(() -> TodayParsers.parseGoldUsdPerOunce("{\"price\":0}")).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void gdacsFeedGivesCambodiaEventsWithStableIds() throws Exception {
        List<GdacsEvent> events = TodayParsers.parseGdacs(sample("gdacs.json"));

        assertThat(events).hasSize(8);
        GdacsEvent first = events.get(0);
        assertThat(first.externalId()).isEqualTo("gdacs:FL:1104132");
        assertThat(first.level()).isEqualTo("info");
        assertThat(first.title()).startsWith("Flood in Cambodia");
        assertThat(first.url()).contains("gdacs.org");
        assertThat(first.startsAt()).isBefore(first.endsAt());
        assertThat(events).extracting(GdacsEvent::externalId).doesNotHaveDuplicates();
        assertThat(TodayParsers.parseGdacs("")).isEmpty();
    }

    private static double rate(List<Rate> rates, String currency) {
        return rates.stream().filter(rate -> rate.currency().equals(currency)).findFirst().orElseThrow().khr();
    }

    private static String sample(String name) throws IOException {
        try (var stream = TodayParsersTest.class.getResourceAsStream("/today/" + name)) {
            return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        }
    }
}
