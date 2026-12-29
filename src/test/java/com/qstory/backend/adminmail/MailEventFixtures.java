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

    /** 사전 신청 티켓 시안(199). 본문 둘째 문단, 목록 이름 1/2/3, 사전 신청 단계 문구·강조·가격표·기간. */
    static final Path PREREG_TICKET = Path.of("src/main/resources/db/schema/199-mail-event-prereg-ticket.sql");

    /**
     * 199의 값과 조건. intro(바꿀 값), introWas(조건), labels(바꿀 값 3개), labelsWas(조건 3개), notice, noticeWas,
     * buttonLabel, buttonLabelWas, badge, prices, periods(둘은 json 글자).
     */
    static Map<String, Object> preregTicketMigration() throws java.io.IOException {
        String sql = Files.readString(PREREG_TICKET).replace("\r\n", "\n");
        String[] parts = sql.split("(?m)^update public\\.mail_event");
        String intro = parts[1];
        String labels = parts[2];
        String phase = parts[3];
        Map<String, Object> m = new java.util.LinkedHashMap<>();
        String introSet = between(intro, "to_jsonb(", "updated_at").strip();
        m.put("intro", sqlText(introSet.substring(0, introSet.lastIndexOf("))"))));
        m.put("introWas", sqlText(between(intro, "block ->> 'intro' = ", ";")));
        List<String> to = new ArrayList<>();
        Matcher set = Pattern.compile("'\\{schedule,\\d,label}', '\"([^\"]*)\"'").matcher(labels);
        while (set.find()) to.add(set.group(1));
        List<String> was = new ArrayList<>();
        Matcher cond = Pattern.compile("block #>> '\\{schedule,\\d,label}' = '((?:[^']|'')*)'").matcher(labels);
        while (cond.find()) was.add(cond.group(1).replace("''", "'"));
        m.put("labels", to);
        m.put("labelsWas", was);
        m.put("notice", sqlText(between(phase, "'notice', ", "'buttonLabel'").strip().replaceAll(",$", "")));
        m.put("buttonLabel", sqlText(between(phase, "'buttonLabel', ", "'badge'").strip().replaceAll(",$", "")));
        m.put("badge", sqlText(between(phase, "'badge', ", "'prices'").strip().replaceAll(",$", "")));
        List<String> json = jsonLiterals(phase, "'prices'");
        m.put("prices", json.get(0));
        m.put("periods", json.get(1));
        m.put("noticeWas", sqlText(between(phase, "phases -> 1 ->> 'notice' = ", "and phases -> 1 ->> 'buttonLabel'")));
        m.put("buttonLabelWas", sqlText(between(phase, "phases -> 1 ->> 'buttonLabel' = ", ";")));
        return m;
    }

    private static String between(String s, String from, String to) {
        int a = s.indexOf(from);
        if (a < 0) throw new IllegalStateException("not found: " + from);
        a += from.length();
        int b = s.indexOf(to, a);
        if (b < 0) throw new IllegalStateException("not found: " + to);
        return s.substring(a, b);
    }

    /** '글자' || chr(10) || '글자' 같은 SQL 글자 식을 계산한다. 이 두 가지 조각만 쓴다. */
    static String sqlText(String expr) {
        String e = expr.strip();
        Matcher m = Pattern.compile("'((?:[^']|'')*)'|chr\\(10\\)|\\|\\||\\s+").matcher(e);
        StringBuilder out = new StringBuilder();
        int at = 0;
        while (at < e.length()) {
            if (!m.find(at) || m.start() != at) throw new IllegalStateException("bad sql text: " + e.substring(at));
            if (m.group(1) != null) out.append(m.group(1).replace("''", "'"));
            else if (m.group().startsWith("chr")) out.append('\n');
            at = m.end();
        }
        return out.toString();
    }

    /**
     * 새 DB에 마이그레이션을 다 돌린 뒤의 Winter 1기. 174 시드에 177의 block, phases를 덮고 186의 머리 라벨,
     * 188의 사전 신청 버튼 주소, 199의 사전 신청 티켓 시안을 넣어 저장소와 같은 방법(MailEventRepository)으로 읽는다.
     * 199은 SQL과 같은 조건(지금 값이 같을 때만)으로 덮는다.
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
            applyPreregTicket(mapper, block, phases);
            return new MailEvent(WINTER_ID, "winter-2027-1", "겨울방학 그림책 모험대 1기", true, WINTER_START, WINTER_END,
                    MailEventRepository.block(block), MailEventRepository.phases(phases), WINTER_START, WINTER_START);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    @SuppressWarnings("unchecked")
    private static void applyPreregTicket(ObjectMapper mapper, Map<String, Object> block, List<Map<String, Object>> phases) throws Exception {
        Map<String, Object> t = preregTicketMigration();
        if (t.get("introWas").equals(block.get("intro"))) block.put("intro", t.get("intro"));
        List<Map<String, Object>> schedule = (List<Map<String, Object>>) block.get("schedule");
        List<String> was = (List<String>) t.get("labelsWas");
        if (schedule != null && schedule.size() == 3 && was.equals(schedule.stream().map(r -> String.valueOf(r.get("label"))).toList())) {
            List<String> to = (List<String>) t.get("labels");
            for (int i = 0; i < 3; i++) schedule.get(i).put("label", to.get(i));
        }
        if (phases.size() > 1 && "사전 신청".equals(phases.get(1).get("name")) && t.get("noticeWas").equals(phases.get(1).get("notice"))
                && t.get("buttonLabelWas").equals(phases.get(1).get("buttonLabel"))) {
            Map<String, Object> p = phases.get(1);
            p.put("notice", t.get("notice"));
            p.put("buttonLabel", t.get("buttonLabel"));
            p.put("badge", t.get("badge"));
            p.put("prices", mapper.readValue((String) t.get("prices"), new TypeReference<List<Map<String, Object>>>() {}));
            p.put("periods", mapper.readValue((String) t.get("periods"), new TypeReference<List<Map<String, Object>>>() {}));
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
