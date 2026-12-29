package com.qstory.backend.adminmail;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

/** 200은 저장된 가입 안내 메일 문구에서 띄어쓰기 바뀐 구절만 바꾼다. 바꾼 뒤 구절이 코드 기본 문구와 같아야 한다. */
class WelcomeSpacingMigrationTest {

    private static final Path SQL = Path.of("src/main/resources/db/schema/200-welcome-mail-spacing.sql");

    record Change(String field, String from, String to, String whereField, String wherePhrase) {}

    static List<Change> changes() throws java.io.IOException {
        String sql = Files.readString(SQL).replace("\r\n", "\n");
        Matcher m = Pattern.compile("'\\{(\\w+)}',\\s*to_jsonb\\(replace\\(content ->> '(\\w+)', '([^']*)', '([^']*)'\\)\\)\\),"
                + "[\\s\\S]*?and content ->> '(\\w+)' like '%([^']*)%';").matcher(sql);
        List<Change> out = new ArrayList<>();
        while (m.find()) {
            assertThat(m.group(2)).isEqualTo(m.group(1));
            out.add(new Change(m.group(1), m.group(3), m.group(4), m.group(5), m.group(6)));
        }
        return out;
    }

    @Test
    void everyChangeLandsOnTheCurrentDefaultCopy() throws Exception {
        List<Change> changes = changes();
        assertThat(changes).hasSize(4);
        Map<String, Object> defaults = WelcomeContent.DEFAULTS.asMap();
        for (Change c : changes) {
            // 조건은 바꾸는 칸, 바꾸는 구절과 같아야 한다. 다른 칸을 보고 바꾸면 관리자가 고친 문구를 덮을 수 있다.
            assertThat(c.whereField()).isEqualTo(c.field());
            assertThat(c.wherePhrase()).isEqualTo(c.from());
            String value = (String) defaults.get(c.field());
            assertThat(value).as(c.field()).contains(c.to()).doesNotContain(c.from());
        }
    }
}
