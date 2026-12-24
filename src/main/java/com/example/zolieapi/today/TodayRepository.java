package com.example.zolieapi.today;

import com.example.zolieapi.dto.response.TodayProvinceResponse;
import com.example.zolieapi.dto.response.TodayResponse.Alert;
import com.example.zolieapi.dto.response.TodayResponse.Holiday;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
@RequiredArgsConstructor
public class TodayRepository {

    private static final String ALERT_COLUMNS = "id, level, title_en, title_km, body_en, body_km, "
            + "array_to_string(province_codes, ',') as codes, source_name, source_url, starts_at, expires_at";
    private static final String SEVERITY_ORDER = "case level when 'emergency' then 0 when 'warning' then 1 "
            + "when 'watch' then 2 else 3 end, starts_at desc";

    private static final RowMapper<TodayProvinceResponse> PROVINCE = (rs, row) -> new TodayProvinceResponse(
            rs.getString("code"), rs.getString("name_en"), rs.getString("name_km"), rs.getDouble("lat"),
            rs.getDouble("lon"));

    private static final RowMapper<Alert> ALERT = (rs, row) -> new Alert(
            rs.getObject("id", UUID.class), rs.getString("level"), rs.getString("title_en"), rs.getString("title_km"),
            rs.getString("body_en"), rs.getString("body_km"), splitCodes(rs.getString("codes")),
            rs.getString("source_name"), rs.getString("source_url"), instant(rs.getTimestamp("starts_at")),
            instant(rs.getTimestamp("expires_at")));

    private final NamedParameterJdbcTemplate jdbc;

    public record StoredValue(String payload, String source, String sourceUrl, Instant fetchedAt, Instant validUntil) {
    }

    public List<TodayProvinceResponse> provinces() {
        return jdbc.query("select code, name_en, name_km, lat, lon from provinces order by name_en",
                new MapSqlParameterSource(), PROVINCE);
    }

    public Optional<TodayProvinceResponse> province(String code) {
        return jdbc.query("select code, name_en, name_km, lat, lon from provinces where code = :code",
                new MapSqlParameterSource("code", code), PROVINCE).stream().findFirst();
    }

    public Optional<TodayProvinceResponse> provinceByName(String name) {
        return jdbc.query("select code, name_en, name_km, lat, lon from provinces "
                        + "where replace(lower(name_en), ' ', '') = replace(lower(:name), ' ', '') "
                        + "or replace(name_km, ' ', '') = replace(:name, ' ', '') order by name_en",
                new MapSqlParameterSource("name", name), PROVINCE).stream().findFirst();
    }

    public void saveValue(String key, String provinceCode, String payload, String source, String sourceUrl,
                          Instant validUntil) {
        jdbc.update("""
                insert into today_values (key, province_code, payload, source, source_url, fetched_at, valid_until)
                values (:key, :province, cast(:payload as jsonb), :source, :sourceUrl, now(), :validUntil)
                on conflict (key, (coalesce(province_code, ''))) do update set
                    payload = excluded.payload, source = excluded.source, source_url = excluded.source_url,
                    fetched_at = now(), valid_until = excluded.valid_until
                """, new MapSqlParameterSource("key", key).addValue("province", provinceCode)
                .addValue("payload", payload).addValue("source", source).addValue("sourceUrl", sourceUrl)
                .addValue("validUntil", validUntil == null ? null : Timestamp.from(validUntil)));
    }

    public void extendValue(String key, String provinceCode, Instant validUntil) {
        jdbc.update("update today_values set valid_until = :validUntil where key = :key "
                        + "and coalesce(province_code, '') = coalesce(:province, '')",
                new MapSqlParameterSource("key", key).addValue("province", provinceCode)
                        .addValue("validUntil", validUntil == null ? null : Timestamp.from(validUntil)));
    }

    public Optional<StoredValue> value(String key, String provinceCode) {
        return jdbc.query("select payload::text as payload, source, source_url, fetched_at, valid_until "
                        + "from today_values where key = :key and coalesce(province_code, '') = coalesce(:province, '')",
                new MapSqlParameterSource("key", key).addValue("province", provinceCode),
                (rs, row) -> new StoredValue(rs.getString("payload"), rs.getString("source"),
                        rs.getString("source_url"), instant(rs.getTimestamp("fetched_at")),
                        instant(rs.getTimestamp("valid_until")))).stream().findFirst();
    }

    public void deleteValue(String key) {
        jdbc.update("delete from today_values where key = :key", new MapSqlParameterSource("key", key));
    }

    public List<Alert> activeAlerts(String provinceCode, Instant now) {
        return jdbc.query("select " + ALERT_COLUMNS + " from today_alerts where starts_at <= :now and expires_at > :now "
                        + "and (cardinality(province_codes) = 0 or :province = any(province_codes)) order by "
                        + SEVERITY_ORDER,
                new MapSqlParameterSource("now", Timestamp.from(now)).addValue("province", provinceCode), ALERT);
    }

    public Optional<Alert> alert(UUID id) {
        return jdbc.query("select " + ALERT_COLUMNS + " from today_alerts where id = :id",
                new MapSqlParameterSource("id", id), ALERT).stream().findFirst();
    }

    public UUID insertAlert(Alert alert, UUID createdBy) {
        UUID id = UUID.randomUUID();
        jdbc.update("""
                insert into today_alerts (id, level, title_en, title_km, body_en, body_km, province_codes, source_name,
                                          source_url, starts_at, expires_at, created_by)
                values (:id, :level, :titleEn, :titleKm, :bodyEn, :bodyKm, cast(:codes as text[]), :sourceName,
                        :sourceUrl, :startsAt, :expiresAt, :createdBy)
                """, alertParams(alert).addValue("id", id).addValue("createdBy", createdBy));
        return id;
    }

    public void updateAlert(Alert alert) {
        jdbc.update("""
                update today_alerts set level = :level, title_en = :titleEn, title_km = :titleKm, body_en = :bodyEn,
                    body_km = :bodyKm, province_codes = cast(:codes as text[]), source_name = :sourceName,
                    source_url = :sourceUrl, starts_at = :startsAt, expires_at = :expiresAt
                where id = :id
                """, alertParams(alert).addValue("id", alert.id()));
    }

    public boolean deleteAlert(UUID id) {
        return jdbc.update("delete from today_alerts where id = :id", new MapSqlParameterSource("id", id)) > 0;
    }

    public void upsertExternalAlert(String externalId, Alert alert) {
        jdbc.update("""
                insert into today_alerts (external_id, level, title_en, body_en, province_codes, source_name, source_url,
                                          starts_at, expires_at)
                values (:externalId, :level, :titleEn, :bodyEn, '{}', :sourceName, :sourceUrl, :startsAt, :expiresAt)
                on conflict (external_id) where external_id is not null do update set
                    level = excluded.level, title_en = excluded.title_en, body_en = excluded.body_en,
                    source_url = excluded.source_url, starts_at = excluded.starts_at, expires_at = excluded.expires_at
                """, alertParams(alert).addValue("externalId", externalId));
    }

    public List<Holiday> holidays(LocalDate from, LocalDate to) {
        return jdbc.query("select date, name_en, name_km from today_holidays where date between :from and :to order by date",
                new MapSqlParameterSource("from", from).addValue("to", to),
                (rs, row) -> new Holiday(rs.getDate("date").toLocalDate().toString(), rs.getString("name_en"),
                        rs.getString("name_km")));
    }

    public void replaceHolidays(int year, List<Holiday> holidays) {
        jdbc.update("delete from today_holidays where date between :from and :to",
                new MapSqlParameterSource("from", LocalDate.of(year, 1, 1)).addValue("to", LocalDate.of(year, 12, 31)));
        for (Holiday holiday : holidays) {
            jdbc.update("insert into today_holidays (date, name_en, name_km) values (:date, :nameEn, :nameKm)",
                    new MapSqlParameterSource("date", LocalDate.parse(holiday.date())).addValue("nameEn", holiday.nameEn())
                            .addValue("nameKm", holiday.nameKm()));
        }
    }

    private static MapSqlParameterSource alertParams(Alert alert) {
        String codes = alert.provinceCodes() == null || alert.provinceCodes().isEmpty()
                ? "{}"
                : "{" + String.join(",", alert.provinceCodes()) + "}";
        return new MapSqlParameterSource("level", alert.level()).addValue("titleEn", alert.titleEn())
                .addValue("titleKm", alert.titleKm()).addValue("bodyEn", alert.bodyEn()).addValue("bodyKm", alert.bodyKm())
                .addValue("codes", codes).addValue("sourceName", alert.sourceName()).addValue("sourceUrl", alert.sourceUrl())
                .addValue("startsAt", Timestamp.from(alert.startsAt())).addValue("expiresAt", Timestamp.from(alert.expiresAt()));
    }

    private static List<String> splitCodes(String codes) {
        return codes == null || codes.isBlank() ? List.of() : Arrays.asList(codes.split(","));
    }

    private static Instant instant(Timestamp timestamp) {
        return timestamp == null ? null : timestamp.toInstant();
    }
}
