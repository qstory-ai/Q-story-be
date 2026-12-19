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

/** 테스트용 이벤트. Winter 1기는 마이그레이션(174) 시드를 그대로 읽어 만든다. 시드 문구가 바뀌면 테스트도 그 문구로 돈다. */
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

    /** 시드 insert의 block, phases JSON을 꺼내 저장소와 같은 방법(MailEventRepository)으로 읽는다. */
    static MailEvent winter() {
        try {
            String sql = Files.readString(SEED);
            String insert = sql.substring(sql.indexOf("insert into public.mail_event"));
            Matcher m = Pattern.compile("'(\\{.*?\\}|\\[.*?\\])'::jsonb").matcher(insert);
            List<String> json = new ArrayList<>();
            while (m.find()) json.add(m.group(1));
            ObjectMapper mapper = new ObjectMapper();
            Map<String, Object> block = mapper.readValue(json.get(0), new TypeReference<>() {});
            List<Map<String, Object>> phases = mapper.readValue(json.get(1), new TypeReference<>() {});
            return new MailEvent(WINTER_ID, "winter-2027-1", "겨울방학 그림책 모험대 1기", true, WINTER_START, WINTER_END,
                    MailEventRepository.block(block), MailEventRepository.phases(phases), WINTER_START, WINTER_START);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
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
