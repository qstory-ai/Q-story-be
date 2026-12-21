package com.qstory.backend.acquisition;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class AcquisitionRepository {

    private final JdbcTemplate jdbc;

    public AcquisitionRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    boolean exists(UUID userId) {
        Boolean found = jdbc.queryForObject(
                "select exists (select 1 from public.user_acquisition where user_id = ?)", Boolean.class, userId);
        return Boolean.TRUE.equals(found);
    }

    AcquisitionService.Utm sessionUtm(UUID sessionId) {
        List<AcquisitionService.Utm> rows = jdbc.query(
                "select utm_source, utm_medium, utm_campaign, utm_content from public.story_sessions where id = ?",
                (rs, i) -> new AcquisitionService.Utm(
                        AcquisitionService.clean(rs.getString(1)), AcquisitionService.clean(rs.getString(2)),
                        AcquisitionService.clean(rs.getString(3)), AcquisitionService.clean(rs.getString(4))),
                sessionId);
        return rows.isEmpty() ? null : rows.get(0);
    }

    void insertIfAbsent(UUID userId, UUID sessionId, AcquisitionService.Utm utm, Instant firstSeenAt, Instant now) {
        jdbc.update("""
                insert into public.user_acquisition
                    (user_id, beta_session_id, utm_source, utm_medium, utm_campaign, utm_content, first_seen_at, recorded_at)
                values (?, ?, ?, ?, ?, ?, ?, ?)
                on conflict (user_id) do nothing""",
                userId, sessionId, utm.source(), utm.medium(), utm.campaign(), utm.content(),
                firstSeenAt == null ? null : Timestamp.from(firstSeenAt), Timestamp.from(now));
    }
}
