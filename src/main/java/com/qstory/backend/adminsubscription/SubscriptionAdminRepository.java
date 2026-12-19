package com.qstory.backend.adminsubscription;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * 관리자 이용권 화면의 목록 조회와 변경 기록(168-subscription-admin-log.sql).
 *
 * <p>개인 이용권 목록은 탈퇴하지 않은 보호자·선생님 계정, 기관 이용권 목록은 모든 기관이다. 검색어는 이름·아이디·이메일(기관은 기관 이름과
 * 원장 이름)에 대소문자 없이 부분 일치한다. 한 쪽에 50개씩 보여 주고 51번째가 있으면 다음 쪽이 있다고 알린다.
 */
@Repository
public class SubscriptionAdminRepository {

    static final int PAGE_SIZE = 50;

    public record Row(SubscriptionTarget kind, UUID id, String name, String detail, String storedStatus,
                      Instant expiresAt, Integer seats, Instant updatedAt, boolean qaTestAccount) {}

    public record Log(UUID id, SubscriptionTarget kind, UUID targetId, String targetName, String action, Integer days,
                      String beforeStatus, Instant beforeExpiresAt, Integer beforeSeats,
                      String afterStatus, Instant afterExpiresAt, Integer afterSeats,
                      String reason, String actorName, Instant createdAt) {}

    public record NewLog(SubscriptionTarget kind, UUID targetId, String action, Integer days,
                         String beforeStatus, Instant beforeExpiresAt, Integer beforeSeats,
                         String afterStatus, Instant afterExpiresAt, Integer afterSeats,
                         String reason, UUID actorId) {}

    private static final String PERSONAL = """
            select u.id, u.display_name as name,
                   concat_ws(' · ', case u.role when 'PARENT' then '보호자' when 'TUTOR' then '선생님' else u.role end,
                             u.login_id, nullif(trim(u.email), '')) as detail,
                   u.subscription_status as status, u.subscription_expires_at as expires_at,
                   null::integer as seats, u.subscription_updated_at as updated_at, u.qa_test_account
            from public.app_user u
            where u.deleted_at is null and u.role in ('PARENT', 'TUTOR')
              %s
            order by u.subscription_updated_at desc nulls last, u.created_at desc
            limit ? offset ?
            """;
    private static final String PERSONAL_QUERY = """
            and (u.display_name ilike ? or u.login_id ilike ? or coalesce(u.email, '') ilike ?)
            """;

    private static final String ORGANIZATION = """
            select o.id, o.name,
                   concat_ws(' · ', o.institution_type, d.directors) as detail,
                   o.subscription_status as status, o.subscription_expires_at as expires_at,
                   o.subscription_seats as seats, o.subscription_updated_at as updated_at,
                   coalesce(d.qa_test, false) as qa_test_account
            from public.organization o
            left join lateral (
                select string_agg(u.display_name, ', ' order by u.created_at) as directors,
                       bool_or(u.qa_test_account) as qa_test
                from public.app_user u
                where u.organization_id = o.id and u.role = 'DIRECTOR' and u.deleted_at is null
            ) d on true
            where true
              %s
            order by o.subscription_updated_at desc nulls last, o.created_at desc
            limit ? offset ?
            """;
    private static final String ORGANIZATION_QUERY = """
            and (o.name ilike ? or coalesce(d.directors, '') ilike ?)
            """;

    private static final String LOGS = """
            select l.*, a.display_name as actor_name,
                   case l.target_type when 'PERSONAL' then (select u.display_name from public.app_user u where u.id = l.target_id)
                                      else (select o.name from public.organization o where o.id = l.target_id) end as target_name
            from public.subscription_admin_log l
            left join public.app_user a on a.id = l.actor_id
            %s
            order by l.created_at desc
            limit ? offset ?
            """;

    private final JdbcTemplate jdbc;

    public SubscriptionAdminRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** 한 쪽 + 다음 쪽이 있는지 보려고 한 개 더(PAGE_SIZE + 1) 읽는다. */
    public List<Row> search(SubscriptionTarget kind, String query, int page) {
        List<Object> args = new ArrayList<>();
        String filter = "";
        if (query != null && !query.isBlank()) {
            String like = "%" + escapeLike(query.trim()) + "%";
            if (kind == SubscriptionTarget.PERSONAL) {
                filter = PERSONAL_QUERY;
                args.addAll(List.of(like, like, like));
            } else {
                filter = ORGANIZATION_QUERY;
                args.addAll(List.of(like, like));
            }
        }
        args.add(PAGE_SIZE + 1);
        args.add(page * PAGE_SIZE);
        String sql = (kind == SubscriptionTarget.PERSONAL ? PERSONAL : ORGANIZATION).formatted(filter);
        return jdbc.query(sql, (rs, i) -> row(kind, rs), args.toArray());
    }

    public Optional<Row> find(SubscriptionTarget kind, UUID id) {
        String sql = (kind == SubscriptionTarget.PERSONAL ? PERSONAL : ORGANIZATION)
                .formatted(kind == SubscriptionTarget.PERSONAL ? "and u.id = ?" : "and o.id = ?");
        return jdbc.query(sql, (rs, i) -> row(kind, rs), id, 1, 0).stream().findFirst();
    }

    public void insertLog(NewLog log) {
        jdbc.update("""
                insert into public.subscription_admin_log
                    (target_type, target_id, action, days, before_status, before_expires_at, before_seats,
                     after_status, after_expires_at, after_seats, reason, actor_id)
                values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """,
                log.kind().name(), log.targetId(), log.action(), log.days(), log.beforeStatus(), ts(log.beforeExpiresAt()),
                log.beforeSeats(), log.afterStatus(), ts(log.afterExpiresAt()), log.afterSeats(), log.reason(), log.actorId());
    }

    /** 최근 변경 기록. 대상을 주면 그 대상 것만. 한 개 더 읽어 다음 쪽 여부를 본다. */
    public List<Log> logs(SubscriptionTarget kind, UUID targetId, int page) {
        List<Object> args = new ArrayList<>();
        String filter = "";
        if (kind != null && targetId != null) {
            filter = "where l.target_type = ? and l.target_id = ?";
            args.add(kind.name());
            args.add(targetId);
        }
        args.add(PAGE_SIZE + 1);
        args.add(page * PAGE_SIZE);
        return jdbc.query(LOGS.formatted(filter), (rs, i) -> new Log(
                rs.getObject("id", UUID.class), SubscriptionTarget.valueOf(rs.getString("target_type")),
                rs.getObject("target_id", UUID.class), rs.getString("target_name"), rs.getString("action"),
                (Integer) rs.getObject("days"), rs.getString("before_status"), instant(rs, "before_expires_at"),
                (Integer) rs.getObject("before_seats"), rs.getString("after_status"), instant(rs, "after_expires_at"),
                (Integer) rs.getObject("after_seats"), rs.getString("reason"), rs.getString("actor_name"),
                instant(rs, "created_at")), args.toArray());
    }

    private static Row row(SubscriptionTarget kind, ResultSet rs) throws SQLException {
        return new Row(kind, rs.getObject("id", UUID.class), rs.getString("name"), rs.getString("detail"),
                rs.getString("status"), instant(rs, "expires_at"), (Integer) rs.getObject("seats"),
                instant(rs, "updated_at"), rs.getBoolean("qa_test_account"));
    }

    private static Instant instant(ResultSet rs, String column) throws SQLException {
        Timestamp value = rs.getTimestamp(column);
        return value == null ? null : value.toInstant();
    }

    private static Timestamp ts(Instant value) {
        return value == null ? null : Timestamp.from(value);
    }

    static String escapeLike(String value) {
        return value.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
    }
}
