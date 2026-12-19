package com.qstory.backend.adminnotice;

import com.qstory.backend.adminmail.MailAudience;
import com.qstory.backend.identity.Role;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/** 앱 알림 받는 사람 고르기와 보낸 기록(173). 받는 사람은 이메일과 상관없이 고객 계정 전부에서 고른다. */
@Repository
public class AdminNoticeRepository {

    public record Recipient(UUID userId, Role role) {}

    public record Campaign(UUID id, String audience, String title, String body, String link, int recipientCount,
            int pushTargetCount, int storedCount, int failedCount, String status, Instant createdAt, Instant finishedAt) {}

    /** 고객 계정(보호자, 선생님, 기관 관리자). 지운 계정과 QA 시험 계정은 뺀다. */
    private static final String CUSTOMERS = """
            from public.app_user u
            left join public.notification_settings ns on ns.user_id = u.id
            where u.role in ('PARENT', 'TUTOR', 'DIRECTOR')
              and u.deleted_at is null
              and not u.qa_test_account
            %s
            """;

    /** 회원 메일 MARKETING_ONLY와 같은 기준. 마케팅 수신이 켜져 있고 동의 기록도 있어야 한다. */
    private static final String MARKETING_ONLY = """
            and coalesce(ns.marketing_enabled, false)
            and exists (select 1 from public.user_consent c
                        where c.user_id = u.id and c.consent_type = 'MARKETING' and c.agreed)
            """;

    private final JdbcTemplate jdbc;

    public AdminNoticeRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    private static String customers(MailAudience audience) {
        return CUSTOMERS.formatted(audience == MailAudience.MARKETING ? MARKETING_ONLY : "");
    }

    public List<Recipient> recipients(MailAudience audience) {
        return jdbc.query("select u.id, u.role " + customers(audience) + " order by u.created_at",
                (rs, i) -> new Recipient(rs.getObject("id", UUID.class), Role.valueOf(rs.getString("role"))));
    }

    /** 그중 살아 있는 기기 토큰이 하나라도 있는 계정 수. 푸시까지 받을 수 있는 사람이다. */
    public int pushReachable(MailAudience audience) {
        Integer n = jdbc.queryForObject("select count(*) " + customers(audience)
                + " and exists (select 1 from public.push_device_token t where t.user_id = u.id and t.disabled_at is null)",
                Integer.class);
        return n == null ? 0 : n;
    }

    /** 한 계정의 살아 있는 기기 토큰 수. 시험 알림이 푸시까지 가는지 알려 줄 때 쓴다. */
    public int activeDevices(UUID userId) {
        Integer n = jdbc.queryForObject(
                "select count(*) from public.push_device_token where user_id = ? and disabled_at is null", Integer.class, userId);
        return n == null ? 0 : n;
    }

    public boolean sendingInProgress() {
        Boolean busy = jdbc.queryForObject("""
                select exists (select 1 from public.admin_notice_campaign
                               where status = 'SENDING' and created_at > now() - interval '2 hours')
                """, Boolean.class);
        return Boolean.TRUE.equals(busy);
    }

    public UUID createCampaign(MailAudience audience, String title, String body, NoticeLink link,
            int recipientCount, int pushTargetCount, UUID by) {
        return jdbc.queryForObject("""
                insert into public.admin_notice_campaign (audience, title, body, link, recipient_count, push_target_count, created_by)
                values (?, ?, ?, ?, ?, ?, ?) returning id
                """, UUID.class, audience.name(), title, body, link.name(), recipientCount, pushTargetCount, by);
    }

    public void progress(UUID id, int stored, int failed) {
        jdbc.update("update public.admin_notice_campaign set stored_count = ?, failed_count = ? where id = ?", stored, failed, id);
    }

    public void finish(UUID id, int stored, int failed) {
        jdbc.update("update public.admin_notice_campaign set stored_count = ?, failed_count = ?, status = 'DONE', finished_at = now() where id = ?",
                stored, failed, id);
    }

    public List<Campaign> campaigns(int limit) {
        return jdbc.query("""
                select id, audience, title, body, link, recipient_count, push_target_count, stored_count, failed_count,
                       status, created_at, finished_at
                from public.admin_notice_campaign order by created_at desc limit ?
                """, (rs, i) -> new Campaign(rs.getObject("id", UUID.class), rs.getString("audience"), rs.getString("title"),
                rs.getString("body"), rs.getString("link"), rs.getInt("recipient_count"), rs.getInt("push_target_count"),
                rs.getInt("stored_count"), rs.getInt("failed_count"), rs.getString("status"),
                instant(rs.getTimestamp("created_at")), instant(rs.getTimestamp("finished_at"))), limit);
    }

    private static Instant instant(Timestamp ts) {
        return ts == null ? null : ts.toInstant();
    }
}
