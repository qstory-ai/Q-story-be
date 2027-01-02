package com.qstory.backend.adminmail;

import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * 메일 한 통마다 누구에게 어떤 메일이 갔는지 남긴다(db/schema/207 mail_send_log).
 *
 * <p>받는 주소는 저장하지 않는다. 보낼 때 주소로 계정과 겨울 사전신청을 찾아 id만 남긴다. 계정은 email 칸, 없으면 이메일 모양
 * 아이디로 찾는다(회원 메일 받는 사람과 같은 기준). 기록이 실패해도 메일 보내기는 그대로 진행한다.
 */
@Component
public class MailSendLog {

    private static final Logger log = LoggerFactory.getLogger(MailSendLog.class);
    static final Duration RETENTION = Duration.ofDays(365);
    static final int MAX_ROWS = 200;

    /** 관리자 화면 한 줄. email은 지금 계정이나 신청에 있는 주소다(저장한 값이 아니다). 둘 다 없으면 null. */
    public record Entry(long id, Instant sentAt, String subject, String status, String error, UUID userId, String userName,
                        String email, UUID preregId) {}

    private static final String INSERT = """
            insert into public.mail_send_log (user_id, prereg_id, subject, status, error)
            values (
                (select u.id from public.app_user u
                 where u.deleted_at is null
                   and lower(coalesce(nullif(trim(u.email), ''), case when u.login_id like '%@%' then u.login_id end)) = ?
                 order by u.created_at desc nulls last limit 1),
                (select p.id from public.winter_prereg p where p.email = ? order by p.canceled_at is null desc, p.created_at desc limit 1),
                ?, ?, ?)
            """;

    private static final String SELECT = """
            select l.id, l.sent_at, l.subject, l.status, l.error, l.user_id, u.display_name,
                   coalesce(nullif(trim(u.email), ''), case when u.login_id like '%%@%%' then u.login_id end, p.email) as email,
                   l.prereg_id
            from public.mail_send_log l
            left join public.app_user u on u.id = l.user_id
            left join public.winter_prereg p on p.id = l.prereg_id
            %s
            order by l.sent_at desc, l.id desc
            limit ?
            """;

    private final JdbcTemplate jdbc;

    public MailSendLog(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** 한 통 보낸 결과를 남긴다. error는 실패했을 때 예외(클래스 이름만 남긴다). */
    public void record(String to, String subject, Exception error) {
        try {
            String email = to == null ? "" : to.trim().toLowerCase();
            String subj = subject == null ? "" : subject.length() > 300 ? subject.substring(0, 300) : subject;
            jdbc.update(INSERT, email, email, subj, error == null ? "SENT" : "FAILED",
                    error == null ? null : error.getClass().getSimpleName());
        } catch (RuntimeException e) {
            log.warn("mail-send-log.record-failed error={}", e.getClass().getSimpleName());
        }
    }

    /**
     * 최근 기록. query가 있으면 그 이메일(또는 아이디)의 계정과 사전신청에 간 메일만 본다. 대소문자는 가리지 않는다.
     */
    public List<Entry> recent(String query) {
        String q = query == null ? "" : query.trim().toLowerCase();
        if (q.isEmpty()) return jdbc.query(SELECT.formatted(""), (rs, i) -> entry(rs), MAX_ROWS);
        String where = """
                where l.user_id in (select u2.id from public.app_user u2
                                    where lower(trim(u2.email)) = ? or lower(u2.login_id) = ?)
                   or l.prereg_id in (select p2.id from public.winter_prereg p2 where p2.email = ?)
                """;
        return jdbc.query(SELECT.formatted(where), (rs, i) -> entry(rs), q, q, q, MAX_ROWS);
    }

    private static Entry entry(java.sql.ResultSet rs) throws java.sql.SQLException {
        Timestamp at = rs.getTimestamp("sent_at");
        return new Entry(rs.getLong("id"), at == null ? null : at.toInstant(), rs.getString("subject"), rs.getString("status"),
                rs.getString("error"), rs.getObject("user_id", UUID.class), rs.getString("display_name"), rs.getString("email"),
                rs.getObject("prereg_id", UUID.class));
    }

    /** 1년 지난 기록을 지운다. 매일 새벽(한국 시간 4시 35분). */
    @Scheduled(cron = "0 35 19 * * *", zone = "UTC")
    public void deleteExpired() {
        int deleted = jdbc.update("delete from public.mail_send_log where sent_at < ?",
                Timestamp.from(Instant.now().minus(RETENTION)));
        if (deleted > 0) log.info("mail-send-log.deleted count={}", deleted);
    }
}
