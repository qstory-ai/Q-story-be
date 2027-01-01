package com.qstory.backend.adminmail;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * 회원 메일 받는 사람 목록과 틀·보낸 기록(166-admin-mail.sql).
 *
 * <p>받는 사람은 탈퇴하지 않은 고객 계정(보호자·선생님·원장)이다. 이메일은 email 칸, 없으면 이메일 모양 아이디(9월 초 이전 계정)를 쓴다.
 * 같은 주소는 한 번만 보낸다. 마케팅 수신은 지금 설정이 켜져 있고 동의 기록도 있어야 한다(그라파나 164 뷰의 '동의'와 같은 기준).
 */
@Repository
public class AdminMailRepository {

    /** ref는 수신 거부 링크에 넣는 id다. 회원 메일은 계정 id, 사전신청 구매 안내는 신청 id. 모르면 null. */
    public record Recipient(String name, String email, UUID ref) {
        public Recipient(String name, String email) {
            this(name, email, null);
        }
    }

    /** 1월 4일 할인 구매 안내(SystemMail.WINTER_PURCHASE_GUIDE) 받는 사람. product는 신청 때 고른 상품(BASIC, PREMIUM, UNDECIDED, null). */
    public record PreregRecipient(UUID id, String email, String product) {
        public PreregRecipient(String email, String product) {
            this(null, email, product);
        }
    }
    public record Template(String subject, String body, boolean enabled, String imageType, byte[] image, Instant updatedAt,
                           String content) {}
    /** 가입 안내 메일 받는 사람. marketing은 받는 지금 마케팅 수신이 켜져 있고 동의 기록도 있는지(MARKETING_ONLY와 같은 기준). */
    public record WelcomeRecipient(String name, String email, String role, boolean marketing) {}
    /** body는 보낸 그대로의 본문. 화면에서 '이 내용으로 다시 쓰기'에 쓴다. 이미지는 저장하지 않아 hasImage만 남는다. */
    public record Campaign(UUID id, String audience, String subject, String body, boolean hasImage, int recipientCount,
                           int sentCount, int failedCount, String status, Instant createdAt, Instant finishedAt) {}
    /** 이름 붙여 저장해 둔 홍보·안내 메일 틀(172-mail-saved-template.sql). */
    public record SavedTemplate(UUID id, String name, String audience, String subject, String body, Instant updatedAt) {}

    private static final String RECIPIENTS = """
            select distinct on (lower(t.email)) t.id, t.name, t.email from (
                select u.id, u.display_name as name,
                       coalesce(nullif(trim(u.email), ''), case when u.login_id like '%%@%%' then u.login_id end) as email
                from public.app_user u
                left join public.notification_settings ns on ns.user_id = u.id
                where u.role in ('PARENT', 'TUTOR', 'DIRECTOR')
                  and u.deleted_at is null
                  and not u.qa_test_account
                  %s
            ) t
            where t.email like '%%_@_%%' and t.email not like '%%@deleted.invalid'
            order by lower(t.email)
            """;
    private static final String MARKETING_ONLY = """
            and coalesce(ns.marketing_enabled, false)
                  and exists (select 1 from public.user_consent c
                              where c.user_id = u.id and c.consent_type = 'MARKETING' and c.agreed)
            """;

    /**
     * MARKETING_NOT_PREREG에 붙이는 조건. 이번 모험대 사전신청이 살아 있는 사람은 뺀다.
     * 회원으로 신청했으면 user_id로, 비회원으로 신청했으면 신청 이메일(소문자)로 맞춘다.
     */
    private static final String NOT_PREREG = """
            and not exists (select 1 from public.winter_prereg p
                              where p.event_code = '%s'
                                and p.canceled_at is null
                                and (p.user_id = u.id
                                     or p.email = lower(coalesce(nullif(trim(u.email), ''), u.login_id))))
            """;

    private final JdbcTemplate jdbc;

    public AdminMailRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * 사전신청 구매 안내 받는 사람. 신청 이메일(소문자)로 보낸다. 가입해 user_id가 붙은 신청은 회원 이름을 쓰고, 없으면 이름이 비어
     * {이름}이 "회원"으로 바뀐다. QA 계정과 탈퇴 계정에 붙은 신청, 이미 모험대 이용권을 산(결제 대기 포함) 이메일은 뺀다.
     */
    private static final String WINTER_PREREG_PURCHASE = """
            select distinct on (p.email) p.id, u.display_name as name, p.email, p.product
            from public.winter_prereg p
            left join public.app_user u on u.id = p.user_id
            where p.event_code = ?
              and p.canceled_at is null
              and p.purchase_mail_opt_in
              and p.email like '%_@_%'
              and (u.id is null or (u.deleted_at is null and not u.qa_test_account))
              and not exists (select 1 from public.winter_order o
                              where o.event_code = p.event_code
                                and o.status in ('PENDING', 'CHECKING', 'PAID', 'REFUND_REQUESTED')
                                and (o.prereg_id = p.id or o.user_id = p.user_id or lower(o.account_email) = p.email))
            order by p.email
            """;

    /** 사전신청 구매 안내 받는 사람과 고른 상품. 걸러 내는 조건은 WINTER_PREREG_PURCHASE 받는 사람과 같다. */
    public List<PreregRecipient> winterPreregPurchaseRecipients() {
        return jdbc.query(WINTER_PREREG_PURCHASE, (rs, i) -> new PreregRecipient(rs.getObject("id", UUID.class),
                        rs.getString("email"), rs.getString("product")),
                com.qstory.backend.winterprereg.WinterPreregService.EVENT_CODE);
    }

    public List<Recipient> recipients(MailAudience audience) {
        if (audience == MailAudience.WINTER_PREREG_PURCHASE) {
            return jdbc.query(WINTER_PREREG_PURCHASE, (rs, i) -> new Recipient(rs.getString("name"), rs.getString("email"),
                            rs.getObject("id", UUID.class)),
                    com.qstory.backend.winterprereg.WinterPreregService.EVENT_CODE);
        }
        String filter = switch (audience) {
            case MARKETING -> MARKETING_ONLY;
            case MARKETING_NOT_PREREG -> MARKETING_ONLY
                    + NOT_PREREG.formatted(com.qstory.backend.winterprereg.WinterPreregService.EVENT_CODE);
            default -> "";
        };
        String sql = RECIPIENTS.formatted(filter);
        return jdbc.query(sql, (rs, i) -> new Recipient(rs.getString("name"), rs.getString("email"), rs.getObject("id", UUID.class)));
    }

    public Optional<Template> template(String key) {
        return jdbc.query("select subject, body, enabled, image_type, image, updated_at, content::text as content"
                        + " from public.mail_template where template_key = ?",
                (rs, i) -> new Template(rs.getString("subject"), rs.getString("body"), rs.getBoolean("enabled"),
                        rs.getString("image_type"), rs.getBytes("image"), rs.getTimestamp("updated_at").toInstant(),
                        rs.getString("content")),
                key).stream().findFirst();
    }

    /** 디자인된 가입 안내 메일 문구(JSON)와 켜기 여부. 예전 본문·이미지 칸은 비운다. */
    public void saveDesignedTemplate(String key, String subject, String contentJson, boolean enabled, UUID by) {
        jdbc.update("""
                insert into public.mail_template (template_key, subject, body, enabled, image, image_type, content, updated_by, updated_at)
                values (?, ?, '', ?, null, null, ?::jsonb, ?, now())
                on conflict (template_key) do update set subject = excluded.subject, body = '', enabled = excluded.enabled,
                    image = null, image_type = null, content = excluded.content,
                    updated_by = excluded.updated_by, updated_at = now()
                """, key, subject, enabled, contentJson, by);
    }

    /** 가입 안내 메일용 - 방금 가입한 고객 한 명과 역할, 마케팅 수신 여부. 이메일이 없으면 비어 있다. */
    public Optional<WelcomeRecipient> welcomeRecipient(UUID userId) {
        String sql = """
                select u.display_name as name, u.role as role,
                       coalesce(nullif(trim(u.email), ''), case when u.login_id like '%@%' then u.login_id end) as email,
                       (coalesce(ns.marketing_enabled, false)
                        and exists (select 1 from public.user_consent c
                                    where c.user_id = u.id and c.consent_type = 'MARKETING' and c.agreed)) as marketing
                from public.app_user u
                left join public.notification_settings ns on ns.user_id = u.id
                where u.id = ? and u.role in ('PARENT', 'TUTOR', 'DIRECTOR') and u.deleted_at is null
                  and not u.qa_test_account
                """;
        return jdbc.query(sql, (rs, i) -> new WelcomeRecipient(rs.getString("name"), rs.getString("email"),
                        rs.getString("role"), rs.getBoolean("marketing")), userId).stream()
                .filter(r -> r.email() != null && r.email().matches(".+@.+") && !r.email().endsWith("@deleted.invalid"))
                .findFirst();
    }

    public void saveTemplate(String key, String subject, String body, boolean enabled, byte[] image, String imageType, UUID by) {
        jdbc.update("""
                insert into public.mail_template (template_key, subject, body, enabled, image, image_type, updated_by, updated_at)
                values (?, ?, ?, ?, ?, ?, ?, now())
                on conflict (template_key) do update set subject = excluded.subject, body = excluded.body,
                    enabled = excluded.enabled, image = excluded.image, image_type = excluded.image_type,
                    updated_by = excluded.updated_by, updated_at = now()
                """, key, subject, body, enabled, image, imageType, by);
    }

    /** 자동 메일 문구를 지워 기본 문구로 되돌린다(SystemMail). */
    public void deleteMailTemplate(String key) {
        jdbc.update("delete from public.mail_template where template_key = ?", key);
    }

    /** 보내는 중인 메일이 있으면 true. 서버가 재시작돼 멈춘 기록이 계속 막지 않게 최근 2시간만 본다. */
    public boolean sendingInProgress() {
        Boolean busy = jdbc.queryForObject("""
                select exists (select 1 from public.mail_campaign
                               where status = 'SENDING' and created_at > now() - interval '2 hours')
                """, Boolean.class);
        return Boolean.TRUE.equals(busy);
    }

    /** 이 받는 사람 묶음으로 이미 보냈거나 보내는 중이면 true. 한 통도 못 보내고 끝난 기록은 다시 보낼 수 있게 뺀다. */
    public boolean campaignSent(MailAudience audience) {
        Boolean sent = jdbc.queryForObject("""
                select exists (select 1 from public.mail_campaign
                               where audience = ? and (sent_count > 0 or status = 'SENDING'))
                """, Boolean.class, audience.name());
        return Boolean.TRUE.equals(sent);
    }

    public UUID createCampaign(MailAudience audience, String subject, String body, boolean hasImage, int recipients, UUID by) {
        return jdbc.queryForObject("""
                insert into public.mail_campaign (audience, subject, body, has_image, recipient_count, created_by)
                values (?, ?, ?, ?, ?, ?) returning id
                """, UUID.class, audience.name(), subject, body, hasImage, recipients, by);
    }

    public void progress(UUID id, int sent, int failed) {
        jdbc.update("update public.mail_campaign set sent_count = ?, failed_count = ? where id = ?", sent, failed, id);
    }

    public void finish(UUID id, int sent, int failed) {
        jdbc.update("update public.mail_campaign set sent_count = ?, failed_count = ?, status = 'DONE', finished_at = now() where id = ?",
                sent, failed, id);
    }

    public List<Campaign> recentCampaigns(int limit) {
        return jdbc.query("""
                select id, audience, subject, body, has_image, recipient_count, sent_count, failed_count, status, created_at, finished_at
                from public.mail_campaign order by created_at desc limit ?
                """, (rs, i) -> new Campaign(rs.getObject("id", UUID.class), rs.getString("audience"), rs.getString("subject"),
                rs.getString("body"), rs.getBoolean("has_image"), rs.getInt("recipient_count"), rs.getInt("sent_count"), rs.getInt("failed_count"),
                rs.getString("status"), rs.getTimestamp("created_at").toInstant(), instant(rs.getTimestamp("finished_at"))), limit);
    }

    public List<SavedTemplate> savedTemplates() {
        return jdbc.query("select id, name, audience, subject, body, updated_at from public.mail_saved_template order by updated_at desc",
                (rs, i) -> new SavedTemplate(rs.getObject("id", UUID.class), rs.getString("name"), rs.getString("audience"),
                        rs.getString("subject"), rs.getString("body"), rs.getTimestamp("updated_at").toInstant()));
    }

    public int savedTemplateCount() {
        Integer n = jdbc.queryForObject("select count(*) from public.mail_saved_template", Integer.class);
        return n == null ? 0 : n;
    }

    /** 이름이 같으면(대소문자 무시) 덮어쓴다. 저장된 행의 id를 돌려준다. */
    public UUID saveTemplateByName(String name, MailAudience audience, String subject, String body, UUID by) {
        return jdbc.queryForObject("""
                insert into public.mail_saved_template (name, audience, subject, body, updated_by, updated_at)
                values (?, ?, ?, ?, ?, now())
                on conflict ((lower(name))) do update set name = excluded.name, audience = excluded.audience,
                    subject = excluded.subject, body = excluded.body, updated_by = excluded.updated_by, updated_at = now()
                returning id
                """, UUID.class, name, audience.name(), subject, body, by);
    }

    public boolean savedTemplateExists(String name) {
        Boolean found = jdbc.queryForObject("select exists (select 1 from public.mail_saved_template where lower(name) = lower(?))",
                Boolean.class, name);
        return Boolean.TRUE.equals(found);
    }

    public boolean deleteSavedTemplate(UUID id) {
        return jdbc.update("delete from public.mail_saved_template where id = ?", id) > 0;
    }

    private static Instant instant(Timestamp t) {
        return t == null ? null : t.toInstant();
    }
}
