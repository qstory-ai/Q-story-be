package com.qstory.backend.adminmail;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** 테스트용 이벤트. Winter 1기는 마이그레이션(174 시드, 177 시안 문구)을 그대로 읽어 만든다. 마이그레이션 문구가 바뀌면 테스트도 그 문구로 돈다. */
final class MailEventFixtures {

    static final Path SEED = Path.of("src/main/resources/db/schema/174-mail-event.sql");
    static final UUID WINTER_ID = UUID.fromString("00000000-0000-0000-0000-000000002027");
    static final Instant WINTER_START = kst("2026-12-18T00:00:00");
    static final Instant PRESALE_OPENS = kst("2026-12-28T00:00:00");
    static final Instant WINTER_END = kst("2027-01-04T00:00:00");

    private MailEventFixtures() {}

    static Instant kst(String local) {
        return OffsetDateTime.parse(local + "+09:00").toInstant();
    }

    /** 피그마 시안 문구로 바꾸는 마이그레이션(177). 174 원문 그대로인 행만 바꾼다. */
    static final Path FIGMA_COPY = Path.of("src/main/resources/db/schema/177-mail-event-figma-copy.sql");

    /** 대상 나이를 4~9세로 바꾸는 마이그레이션(186). block.eyebrow 한 칸만 바꾼다. */
    static final Path AGE_4_9 = Path.of("src/main/resources/db/schema/186-mail-event-age-4-9.sql");

    /** 186의 바꿀 값(첫째)과 조건 값(둘째). */
    static List<String> ageMigration() throws java.io.IOException {
        String sql = Files.readString(AGE_4_9);
        List<String> out = new ArrayList<>();
        Matcher set = Pattern.compile("to_jsonb\\('((?:[^']|'')*)'::text\\)").matcher(sql);
        if (set.find()) out.add(set.group(1).replace("''", "'"));
        Matcher where = Pattern.compile("block ->> 'eyebrow' = '((?:[^']|'')*)'").matcher(sql);
        if (where.find()) out.add(where.group(1).replace("''", "'"));
        return out;
    }

    /** 사전 신청 단계 버튼을 /winter로 바꾸는 마이그레이션(188). phases[1].buttonUrl 한 칸만 바꾼다. */
    static final Path WINTER_PAGE = Path.of("src/main/resources/db/schema/188-mail-event-winter-page.sql");

    /** 188의 바꿀 주소(첫째), 조건 단계 이름(둘째), 조건 주소(셋째). */
    static List<String> winterPageMigration() throws java.io.IOException {
        String sql = Files.readString(WINTER_PAGE);
        List<String> out = new ArrayList<>();
        Matcher set = Pattern.compile("to_jsonb\\('((?:[^']|'')*)'::text\\)").matcher(sql);
        if (set.find()) out.add(set.group(1).replace("''", "'"));
        Matcher name = Pattern.compile("phases -> 1 ->> 'name' = '((?:[^']|'')*)'").matcher(sql);
        if (name.find()) out.add(name.group(1).replace("''", "'"));
        Matcher url = Pattern.compile("phases -> 1 ->> 'buttonUrl' = '((?:[^']|'')*)'").matcher(sql);
        if (url.find()) out.add(url.group(1).replace("''", "'"));
        return out;
    }

    /**
     * 새 DB에 마이그레이션을 다 돌린 뒤의 Winter 1기. 174 시드에 177의 block, phases를 덮고 186의 머리 라벨,
     * 188의 사전 신청 버튼 주소를 넣어 저장소와 같은 방법(MailEventRepository)으로 읽는다.
     */
    static MailEvent winter() {
        try {
            List<String> seed = jsonLiterals(Files.readString(SEED), "insert into public.mail_event");
            List<String> copy = jsonLiterals(Files.readString(FIGMA_COPY), "update public.mail_event");
            ObjectMapper mapper = new ObjectMapper();
            Map<String, Object> block = mapper.readValue(copy.isEmpty() ? seed.get(0) : copy.get(0), new TypeReference<>() {});
            List<String> age = ageMigration();
            if (age.size() == 2 && age.get(1).equals(block.get("eyebrow"))) block.put("eyebrow", age.get(0));
            List<Map<String, Object>> phases = mapper.readValue(copy.isEmpty() ? seed.get(1) : copy.get(2), new TypeReference<>() {});
            List<String> page = winterPageMigration();
            if (page.size() == 3 && phases.size() > 1 && page.get(1).equals(phases.get(1).get("name"))
                    && page.get(2).equals(phases.get(1).get("buttonUrl"))) phases.get(1).put("buttonUrl", page.get(0));
            return new MailEvent(WINTER_ID, "winter-2027-1", "겨울방학 그림책 모험대 1기", true, WINTER_START, WINTER_END,
                    MailEventRepository.block(block), MailEventRepository.phases(phases), WINTER_START, WINTER_START);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    /** from 뒤에 나오는 '...'::jsonb 글자들. SQL 안 작은따옴표 두 개는 하나로 되돌린다. */
    static List<String> jsonLiterals(String sql, String from) {
        int at = sql.indexOf(from);
        if (at < 0) return List.of();
        Matcher m = Pattern.compile("'((?:[^']|'')*)'::jsonb").matcher(sql.substring(at));
        List<String> json = new ArrayList<>();
        while (m.find()) json.add(m.group(1).replace("''", "'"));
        return json;
    }

    static MailEvent.Slot teaser() {
        return new MailEvent.Slot(winter(), 0);
    }

    static MailEvent.Slot presale() {
        return new MailEvent.Slot(winter(), 1);
    }

    static MailEvent event(String code, boolean enabled, Instant start, Instant end, List<MailEvent.Phase> phases) {
        return new MailEvent(UUID.randomUUID(), code, code, enabled, start, end,
                new MailEvent.Block("", code + " 안내", "", List.of(), "", ""), phases, start, start);
    }

    static MailEvent.Phase phase(String name, Instant start, Instant end) {
        return new MailEvent.Phase(name, start, end, name + " 안내", "", "");
    }
}
