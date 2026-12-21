package com.qstory.backend.adminrecords;

import java.sql.ResultSetMetaData;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * 관리자 화면 "기록 열람"이 읽는 표. 예전 Grafana 연락처·UT 회차 대시보드와 같은 grafana.* 뷰를 그대로 읽는다.
 * 뷰 정의는 db/schema 070(UT), 093(응답), 164(연락처), 169·170(체험 신청)에 있다.
 * 열 이름은 화면에 그대로 보이는 한국어 이름이다. 값은 시각까지 서버에서 한국 시간 글자로 바꿔 보낸다.
 */
@Repository
public class AdminRecordsRepository {

    /** 한 번에 보내는 최대 행 수. 넘으면 truncated로 알린다. */
    static final int MAX_ROWS = 500;

    public record Table(List<String> columns, List<List<Object>> rows, boolean truncated) {}

    private final NamedParameterJdbcTemplate jdbc;

    public AdminRecordsRepository(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    Table query(String sql, Map<String, ?> params) {
        return jdbc.query(sql + " limit " + (MAX_ROWS + 1), params, rs -> {
            ResultSetMetaData meta = rs.getMetaData();
            List<String> columns = new ArrayList<>();
            for (int i = 1; i <= meta.getColumnCount(); i++) columns.add(meta.getColumnLabel(i));
            List<List<Object>> rows = new ArrayList<>();
            boolean truncated = false;
            while (rs.next()) {
                if (rows.size() == MAX_ROWS) {
                    truncated = true;
                    break;
                }
                List<Object> row = new ArrayList<>(columns.size());
                for (int i = 1; i <= columns.size(); i++) row.add(rs.getObject(i));
                rows.add(row);
            }
            return new Table(columns, rows, truncated);
        });
    }
}
