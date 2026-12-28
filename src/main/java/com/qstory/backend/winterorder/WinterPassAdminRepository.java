package com.qstory.backend.winterorder;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * 관리자 이용권 화면 "모험대 이용권" 탭의 보호자 검색.
 *
 * <p>탈퇴하지 않은 보호자 계정을 이름·아이디·이메일에 대소문자 없이 부분 일치로 찾는다. 계정마다 가장 최근 모험대 주문 id와
 * 사전신청 여부(취소하지 않은 신청이 이 계정에 이어졌거나 같은 이메일)를 같이 읽는다. 최근 주문이 있는 계정이 위로 온다.
 * 한 쪽에 50개씩 보여 주고 51번째가 있으면 다음 쪽이 있다고 알린다.
 */
@Repository
public class WinterPassAdminRepository {

    static final int PAGE_SIZE = 50;

    public record Row(UUID userId, String name, String detail, boolean qaTestAccount, boolean prereg, UUID orderId) {}

    private static final String SEARCH = """
            select u.id, u.display_name as name,
                   concat_ws(' · ', u.login_id, nullif(trim(u.email), '')) as detail,
                   u.qa_test_account, o.id as order_id,
                   exists (
                       select 1 from public.winter_prereg p
                       where p.event_code = ? and p.canceled_at is null
                         and (p.user_id = u.id or (u.email is not null and p.email = lower(trim(u.email))))
                   ) as prereg
            from public.app_user u
            left join lateral (
                select w.id, w.created_at from public.winter_order w
                where w.event_code = ? and w.user_id = u.id
                order by w.created_at desc
                limit 1
            ) o on true
            where u.deleted_at is null and u.role = 'PARENT'
              %s
            order by o.created_at desc nulls last, u.created_at desc
            limit ? offset ?
            """;
    private static final String QUERY = """
            and (u.display_name ilike ? or u.login_id ilike ? or coalesce(u.email, '') ilike ?)
            """;

    private final JdbcTemplate jdbc;

    public WinterPassAdminRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** 한 쪽 + 다음 쪽이 있는지 보려고 한 개 더(PAGE_SIZE + 1) 읽는다. */
    public List<Row> search(String eventCode, String query, int page) {
        List<Object> args = new ArrayList<>(List.of(eventCode, eventCode));
        String filter = "";
        if (query != null && !query.isBlank()) {
            String like = "%" + escapeLike(query.trim()) + "%";
            filter = QUERY;
            args.addAll(List.of(like, like, like));
        }
        args.add(PAGE_SIZE + 1);
        args.add(page * PAGE_SIZE);
        return jdbc.query(SEARCH.formatted(filter), (rs, i) -> new Row(rs.getObject("id", UUID.class),
                rs.getString("name"), rs.getString("detail"), rs.getBoolean("qa_test_account"), rs.getBoolean("prereg"),
                rs.getObject("order_id", UUID.class)), args.toArray());
    }

    static String escapeLike(String value) {
        return value.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
    }
}
