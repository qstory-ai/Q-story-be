package com.qstory.backend.adminmail;

import static com.qstory.backend.adminmail.MailEventFixtures.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class MailEventTest {

    @Test
    void winterSeedIsValidAndReadsLikeTheFigmaCopy() {
        MailEvent w = winter();
        w.validate();
        assertThat(w.block().eyebrow()).isEqualTo("겨울방학 그림책 모험대 1기 · 4~9세");
        assertThat(w.block().schedule()).extracting(MailEvent.ScheduleItem::label).containsExactly("월", "수", "금");
        assertThat(w.block().icon()).isEqualTo("snow");
        assertThat(w.phases()).extracting(MailEvent.Phase::name).containsExactly("사전 신청 예고", "사전 신청");
        assertThat(w.phases().get(0).startsAt()).isEqualTo(WINTER_START);
        assertThat(w.phases().get(1).startsAt()).isEqualTo(PRESALE_OPENS);
        assertThat(w.phases().get(0).hasButton()).isFalse();
        assertThat(w.phases().get(1).hasButton()).isTrue();
        // 피그마 MAIL-01 04 티켓 문구(177). 첫 문단이 티켓 제목, 둘째 문단이 점선 아래 안내다.
        assertThat(w.phases().get(0).notice()).startsWith("**12월 28일**, 회원 홈에서\n사전 신청을 시작해요.\n\n");
        assertThat(w.phases()).allSatisfy(p -> assertThat(p.notice())
                .endsWith("사전 신청 시, 1월 4일부터 4주 이용권을\n할인가로 구매할 수 있어요."));
        assertThat(w.block().schedule().get(1).text()).isEqualTo("책 속 주인공과 대화를 나누며\n궁금했던 걸 직접 물어봐요.");
        // 시드 시작은 오늘(12-19) 이전이라 배포되면 바로 진행 중이다.
        assertThat(w.startsAt()).isBefore(kst("2026-12-19T00:00:00"));
    }

    /** 177은 174 원문 그대로인 행만 바꾼다. 조건 글자가 174 시드와 한 글자라도 다르면 운영 DB에서 아무것도 안 바뀐다. */
    @Test
    void figmaCopyMigrationMatchesTheSeedExactly() throws Exception {
        var mapper = new com.fasterxml.jackson.databind.ObjectMapper();
        List<String> seed = jsonLiterals(java.nio.file.Files.readString(SEED), "insert into public.mail_event");
        List<String> copy = jsonLiterals(java.nio.file.Files.readString(FIGMA_COPY), "update public.mail_event");
        assertThat(copy).hasSize(4);
        assertThat(mapper.readTree(copy.get(1))).isEqualTo(mapper.readTree(seed.get(0)));
        assertThat(mapper.readTree(copy.get(3))).isEqualTo(mapper.readTree(seed.get(1)));
        // 바뀌는 칸은 문구뿐이다. 그림(snow), 단계 이름, 시각, 버튼은 그대로다.
        var oldBlock = mapper.readTree(seed.get(0));
        var newBlock = mapper.readTree(copy.get(0));
        assertThat(newBlock.get("icon")).isEqualTo(oldBlock.get("icon"));
        assertThat(newBlock.get("eyebrow")).isEqualTo(oldBlock.get("eyebrow"));
        assertThat(newBlock.get("title")).isEqualTo(oldBlock.get("title"));
        var oldPhases = mapper.readTree(seed.get(1));
        var newPhases = mapper.readTree(copy.get(2));
        for (int i = 0; i < oldPhases.size(); i++) {
            for (String key : List.of("name", "startsAt", "endsAt", "buttonLabel", "buttonUrl")) {
                assertThat(newPhases.get(i).get(key)).isEqualTo(oldPhases.get(i).get(key));
            }
        }
    }

    /** 186은 177까지 돌린 머리 라벨과 글자가 같아야 운영 DB에서 바뀐다. 바뀌는 건 나이뿐이다. */
    @Test
    void ageMigrationMatchesTheFigmaCopyEyebrow() throws Exception {
        var mapper = new com.fasterxml.jackson.databind.ObjectMapper();
        List<String> copy = jsonLiterals(java.nio.file.Files.readString(FIGMA_COPY), "update public.mail_event");
        String before = mapper.readTree(copy.get(0)).get("eyebrow").asText();
        List<String> age = ageMigration();
        assertThat(age).hasSize(2);
        assertThat(age.get(1)).isEqualTo(before);
        assertThat(age.get(0)).isEqualTo(before.replace("5~7세", "4~9세"));
    }

    /** 188은 177까지 돌린 사전 신청 단계 이름, 주소와 글자가 같아야 운영 DB에서 바뀐다. 바뀌는 건 버튼 주소뿐이다. */
    @Test
    void winterPageMigrationMatchesThePresalePhase() throws Exception {
        var mapper = new com.fasterxml.jackson.databind.ObjectMapper();
        List<String> copy = jsonLiterals(java.nio.file.Files.readString(FIGMA_COPY), "update public.mail_event");
        var presale = mapper.readTree(copy.get(2)).get(1);
        List<String> page = winterPageMigration();
        assertThat(page).containsExactly("https://demo.qstory.ai.kr/winter",
                presale.get("name").asText(), presale.get("buttonUrl").asText());
        MailEvent.Phase after = winter().phases().get(1);
        assertThat(after.buttonUrl()).isEqualTo("https://demo.qstory.ai.kr/winter");
        assertThat(after.buttonLabel()).isEqualTo(presale.get("buttonLabel").asText());
        assertThat(after.notice()).isEqualTo(presale.get("notice").asText());
        assertThat(winter().phases().get(0).buttonUrl()).isEmpty();
    }

    @Test
    void winterPhaseFollowsTheClock() {
        MailEvent w = winter();
        assertThat(w.phaseAt(kst("2026-12-17T23:59:59"))).isEmpty();
        assertThat(w.phaseAt(kst("2026-12-19T10:00:00"))).contains(0);
        assertThat(w.phaseAt(kst("2026-12-27T23:59:59.999"))).contains(0);
        assertThat(w.phaseAt(PRESALE_OPENS)).contains(1);
        assertThat(w.phaseAt(kst("2027-01-03T23:59:59"))).contains(1);
        // 1월 4일 0시(서울)에 저절로 끝난다.
        assertThat(w.phaseAt(WINTER_END)).isEmpty();
        assertThat(MailEvent.active(List.of(w), WINTER_END)).isEmpty();
    }

    @Test
    void disabledEventIsNotActive() {
        MailEvent w = winter();
        MailEvent off = new MailEvent(w.id(), w.code(), w.name(), false, w.startsAt(), w.endsAt(), w.block(), w.phases(),
                w.createdAt(), w.updatedAt());
        assertThat(MailEvent.active(List.of(off), kst("2026-12-20T00:00:00"))).isEmpty();
    }

    @Test
    void latestStartingEventWinsWhenSeveralAreRunning() {
        Instant now = kst("2026-12-30T12:00:00");
        MailEvent winter = winter();
        MailEvent later = event("new-year", true, kst("2026-12-29T00:00:00"), kst("2027-01-10T00:00:00"),
                List.of(phase("새해", kst("2026-12-29T00:00:00"), null)));
        MailEvent laterButOff = event("off", false, kst("2026-12-30T00:00:00"), kst("2027-01-10T00:00:00"),
                List.of(phase("꺼짐", kst("2026-12-30T00:00:00"), null)));
        Optional<MailEvent.Slot> active = MailEvent.active(List.of(winter, later, laterButOff), now);
        assertThat(active).get().satisfies(s -> {
            assertThat(s.event().code()).isEqualTo("new-year");
            assertThat(s.phase().name()).isEqualTo("새해");
        });
    }

    @Test
    void phaseEndIsOwnEndThenNextStartThenEventEnd() {
        Instant s = kst("2027-02-01T00:00:00");
        MailEvent e = event("gap", true, s, kst("2027-02-10T00:00:00"), List.of(
                phase("1", s, kst("2027-02-03T00:00:00")),
                phase("2", kst("2027-02-05T00:00:00"), null)));
        assertThat(e.phaseAt(kst("2027-02-02T00:00:00"))).contains(0);
        // 1단계가 끝나고 2단계 전 빈 시간에는 진행 중이 아니다.
        assertThat(e.phaseAt(kst("2027-02-04T00:00:00"))).isEmpty();
        assertThat(MailEvent.active(List.of(e), kst("2027-02-04T00:00:00"))).isEmpty();
        assertThat(e.phaseAt(kst("2027-02-09T23:00:00"))).contains(1);
    }

    @Test
    void validateRejectsBrokenEvents() {
        Instant s = kst("2027-02-01T00:00:00");
        Instant end = kst("2027-02-10T00:00:00");
        assertThatThrownBy(() -> event("Bad Code", true, s, end, List.of(phase("1", s, null))).validate())
                .hasMessageContaining("이벤트 코드");
        assertThatThrownBy(() -> event("ok", true, end, s, List.of(phase("1", s, null))).validate())
                .hasMessageContaining("끝 시각");
        assertThatThrownBy(() -> event("ok", true, s, end, List.of()).validate()).hasMessageContaining("단계를 하나 이상");
        assertThatThrownBy(() -> event("ok", true, s, end, List.of(phase("1", kst("2027-02-05T00:00:00"), null),
                phase("2", kst("2027-02-03T00:00:00"), null))).validate()).hasMessageContaining("순서");
        assertThatThrownBy(() -> event("ok", true, s, end, List.of(phase("1", kst("2027-03-01T00:00:00"), null))).validate())
                .hasMessageContaining("기간 안");
        var halfButton = new MailEvent.Phase("1", s, null, "", "보기", "");
        assertThatThrownBy(() -> event("ok", true, s, end, List.of(halfButton)).validate()).hasMessageContaining("둘 다");
        var jsButton = new MailEvent.Phase("1", s, null, "", "보기", "javascript:alert(1)");
        assertThatThrownBy(() -> event("ok", true, s, end, List.of(jsButton)).validate()).hasMessageContaining("버튼 링크");
    }

    @Test
    void storedJsonRoundTripsThroughRepositoryCodec() {
        MailEvent w = winter();
        var block = MailEventRepository.block(MailEventRepository.blockMap(w.block()));
        var phases = MailEventRepository.phases(w.phases().stream().map(MailEventRepository::phaseMap).toList());
        assertThat(block).isEqualTo(w.block());
        assertThat(phases).isEqualTo(w.phases());
        assertThat(MailEventRepository.time("2026-12-28T00:00:00+09:00")).isEqualTo(PRESALE_OPENS);
        assertThat(MailEventRepository.time("2026-12-27T15:00:00Z")).isEqualTo(PRESALE_OPENS);
    }
}
