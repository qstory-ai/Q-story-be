package com.qstory.backend.adminmail;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/** 관리자가 올린 메일 사진(175-mail-image.sql). 목록에는 파일을 싣지 않는다. */
@Repository
public class MailImageRepository {

    /** 목록용. 파일은 file(key)로 따로 받는다. */
    public record Info(String key, String name, String contentType, int sizeBytes, Integer width, Integer height, Instant createdAt) {}

    private final JdbcTemplate jdbc;

    public MailImageRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public List<Info> recent(int limit) {
        return jdbc.query("""
                select key, name, content_type, size_bytes, width, height, created_at
                from public.mail_image order by created_at desc limit ?
                """, (rs, i) -> new Info(rs.getString("key"), rs.getString("name"), rs.getString("content_type"),
                rs.getInt("size_bytes"), (Integer) rs.getObject("width"), (Integer) rs.getObject("height"),
                ts(rs.getTimestamp("created_at"))), limit);
    }

    public Optional<Info> info(String key) {
        return jdbc.query("""
                select key, name, content_type, size_bytes, width, height, created_at from public.mail_image where key = ?
                """, (rs, i) -> new Info(rs.getString("key"), rs.getString("name"), rs.getString("content_type"),
                rs.getInt("size_bytes"), (Integer) rs.getObject("width"), (Integer) rs.getObject("height"),
                ts(rs.getTimestamp("created_at"))), key).stream().findFirst();
    }

    public boolean keyTaken(String key) {
        Boolean taken = jdbc.queryForObject("select exists (select 1 from public.mail_image where key = ?)", Boolean.class, key);
        return Boolean.TRUE.equals(taken);
    }

    public void insert(String key, String name, AdminMailSender.Image image, Integer width, Integer height, UUID by) {
        jdbc.update("""
                insert into public.mail_image (key, name, content_type, bytes, size_bytes, width, height, created_by)
                values (?, ?, ?, ?, ?, ?, ?, ?)
                """, key, name, image.contentType(), image.bytes(), image.bytes().length, width, height, by);
    }

    /** 키 → 파일. 없는 키는 빠진다. */
    public Map<String, AdminMailSender.Image> files(Collection<String> keys) {
        Map<String, AdminMailSender.Image> out = new LinkedHashMap<>();
        for (String key : keys) {
            jdbc.query("select content_type, bytes from public.mail_image where key = ?",
                    rs -> { out.put(key, new AdminMailSender.Image(rs.getBytes("bytes"), rs.getString("content_type"))); }, key);
        }
        return out;
    }

    private static Instant ts(Timestamp t) {
        return t == null ? null : t.toInstant();
    }
}
