package com.qstory.backend.adminmail;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * 메일 이벤트(174-mail-event.sql). 블록과 단계는 jsonb 칸 block, phases에 둔다.
 *
 * <p>JSON은 이 클래스가 직접 맵으로 바꿔 읽고 쓴다. 시각은 ISO-8601 글자로 저장한다. 앱 ObjectMapper 설정(시간 모듈 등)에 따라
 * 저장 모양이 바뀌지 않게 하려는 것이다. 모르는 칸은 버린다.
 */
@Repository
public class MailEventRepository {

    private static final String COLUMNS = "id, code, name, enabled, starts_at, ends_at, block::text as block, phases::text as phases,"
            + " created_at, updated_at";
    private static final TypeReference<Map<String, Object>> MAP = new TypeReference<>() {};
    private static final TypeReference<List<Map<String, Object>>> LIST = new TypeReference<>() {};

    private final JdbcTemplate jdbc;
    private final ObjectMapper json;

    public MailEventRepository(JdbcTemplate jdbc, ObjectMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    /** 시작이 늦은 것부터. 이벤트는 많아야 수십 개라 다 읽는다. */
    public List<MailEvent> events() {
        return jdbc.query("select " + COLUMNS + " from public.mail_event order by starts_at desc, created_at desc", this::row);
    }

    public Optional<MailEvent> event(UUID id) {
        return jdbc.query("select " + COLUMNS + " from public.mail_event where id = ?", this::row, id).stream().findFirst();
    }

    public boolean codeTaken(String code, UUID exceptId) {
        Boolean taken = jdbc.queryForObject("select exists (select 1 from public.mail_event where code = ? and id is distinct from ?)",
                Boolean.class, code, exceptId);
        return Boolean.TRUE.equals(taken);
    }

    public UUID insert(MailEvent e, UUID by) {
        return jdbc.queryForObject("""
                insert into public.mail_event (code, name, enabled, starts_at, ends_at, block, phases, created_by, updated_by)
                values (?, ?, ?, ?, ?, ?::jsonb, ?::jsonb, ?, ?) returning id
                """, UUID.class, e.code(), e.name().trim(), e.enabled(), Timestamp.from(e.startsAt()), Timestamp.from(e.endsAt()),
                write(blockMap(e.block())), write(e.phases().stream().map(MailEventRepository::phaseMap).toList()), by, by);
    }

    public boolean update(UUID id, MailEvent e, UUID by) {
        return jdbc.update("""
                update public.mail_event set code = ?, name = ?, enabled = ?, starts_at = ?, ends_at = ?, block = ?::jsonb,
                    phases = ?::jsonb, updated_by = ?, updated_at = now()
                where id = ?
                """, e.code(), e.name().trim(), e.enabled(), Timestamp.from(e.startsAt()), Timestamp.from(e.endsAt()),
                write(blockMap(e.block())), write(e.phases().stream().map(MailEventRepository::phaseMap).toList()), by, id) > 0;
    }

    public boolean setEnabled(UUID id, boolean enabled, UUID by) {
        return jdbc.update("update public.mail_event set enabled = ?, updated_by = ?, updated_at = now() where id = ?",
                enabled, by, id) > 0;
    }

    private MailEvent row(ResultSet rs, int i) throws SQLException {
        return new MailEvent(rs.getObject("id", UUID.class), rs.getString("code"), rs.getString("name"), rs.getBoolean("enabled"),
                rs.getTimestamp("starts_at").toInstant(), rs.getTimestamp("ends_at").toInstant(),
                block(read(rs.getString("block"), MAP)), phases(read(rs.getString("phases"), LIST)),
                rs.getTimestamp("created_at").toInstant(), rs.getTimestamp("updated_at").toInstant());
    }

    @SuppressWarnings("unchecked")
    static MailEvent.Block block(Map<String, Object> m) {
        if (m == null) m = Map.of();
        List<MailEvent.ScheduleItem> schedule = new ArrayList<>();
        if (m.get("schedule") instanceof List<?> items) {
            for (Object o : items) {
                if (o instanceof Map<?, ?> item) {
                    schedule.add(new MailEvent.ScheduleItem(str(((Map<String, Object>) item).get("label")),
                            str(((Map<String, Object>) item).get("text"))));
                }
            }
        }
        return new MailEvent.Block(str(m.get("eyebrow")), str(m.get("title")), str(m.get("intro")), schedule,
                str(m.get("outro")), str(m.get("icon")));
    }

    static List<MailEvent.Phase> phases(List<Map<String, Object>> list) {
        if (list == null) return List.of();
        return list.stream().map(m -> new MailEvent.Phase(str(m.get("name")), time(m.get("startsAt")), time(m.get("endsAt")),
                str(m.get("notice")), str(m.get("buttonLabel")), str(m.get("buttonUrl")), str(m.get("badge")),
                rows(m.get("prices")).stream().map(r -> new MailEvent.Price(str(r.get("name")), str(r.get("discount")),
                        str(r.get("list")), str(r.get("sale")))).toList(),
                rows(m.get("periods")).stream().map(r -> new MailEvent.Period(str(r.get("label")), str(r.get("value")))).toList()))
                .toList();
    }

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> rows(Object v) {
        List<Map<String, Object>> out = new ArrayList<>();
        if (v instanceof List<?> items) {
            for (Object o : items) if (o instanceof Map<?, ?> m) out.add((Map<String, Object>) m);
        }
        return out;
    }

    static Map<String, Object> blockMap(MailEvent.Block b) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("eyebrow", b.eyebrow());
        m.put("title", b.title());
        m.put("intro", b.intro());
        m.put("schedule", b.schedule().stream().map(s -> Map.of("label", s.label(), "text", s.text())).toList());
        m.put("outro", b.outro());
        m.put("icon", b.icon());
        return m;
    }

    static Map<String, Object> phaseMap(MailEvent.Phase p) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("name", p.name());
        m.put("startsAt", p.startsAt() == null ? null : p.startsAt().toString());
        m.put("endsAt", p.endsAt() == null ? null : p.endsAt().toString());
        m.put("notice", p.notice());
        m.put("buttonLabel", p.buttonLabel());
        m.put("buttonUrl", p.buttonUrl());
        m.put("badge", p.badge());
        m.put("prices", p.prices().stream().map(r -> {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("name", r.name());
            row.put("discount", r.discount());
            row.put("list", r.list());
            row.put("sale", r.sale());
            return row;
        }).toList());
        m.put("periods", p.periods().stream().map(r -> Map.of("label", r.label(), "value", r.value())).toList());
        return m;
    }

    /** 2026-12-28T00:00:00+09:00처럼 시간대가 붙은 글자와 Z로 끝나는 글자를 다 읽는다. */
    static Instant time(Object v) {
        if (v == null || String.valueOf(v).isBlank()) return null;
        return OffsetDateTime.parse(String.valueOf(v).trim()).toInstant();
    }

    private static String str(Object v) {
        return v == null ? "" : String.valueOf(v);
    }

    private String write(Object o) {
        try {
            return json.writeValueAsString(o);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("mail_event json", e);
        }
    }

    private <T> T read(String text, TypeReference<T> type) {
        if (text == null || text.isBlank()) return null;
        try {
            return json.readValue(text, type);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("mail_event json", e);
        }
    }
}
